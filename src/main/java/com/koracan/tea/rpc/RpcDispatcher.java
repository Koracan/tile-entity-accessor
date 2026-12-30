package com.koracan.tea.rpc;

import java.io.IOException;
import java.io.StringReader;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Map;
import java.util.concurrent.CompletionException;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutionException;
import java.util.function.BooleanSupplier;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonElement;
import com.google.gson.JsonNull;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.google.gson.JsonSyntaxException;
import com.google.gson.stream.JsonReader;
import com.google.gson.stream.JsonToken;
import com.koracan.tea.TeaConfig;
import com.koracan.tea.model.TeaException;

/**
 * JSON-RPC 2.0 dispatcher. Frames are parsed and validated on the calling (network) thread; method bodies always run
 * on the server tick thread through the {@link TickQueue}. Responses, errors and audit records are produced by the
 * dispatcher itself so API modules only deal with params and results.
 */
public class RpcDispatcher implements ApiRegistry {

    private static final Logger LOG = LogManager.getLogger("tea");
    private static final Gson GSON = new GsonBuilder().serializeNulls()
        .create();

    public static final int PARSE_ERROR = -32700;
    public static final int INVALID_REQUEST = -32600;
    public static final int METHOD_NOT_FOUND = -32601;
    public static final int INVALID_PARAMS = -32602;
    public static final int INTERNAL_ERROR = -32603;
    private static final long SLOW_RPC_WARN_NANOS = 50L * 1000L * 1000L;

    private final TickQueue tickQueue;
    private final Map<String, RpcMethod> methods = new ConcurrentHashMap<>();
    private final Map<String, RpcConnection> connections = new ConcurrentHashMap<>();
    private final AuditLogger audit;

    /** Production constructor: audit log is logs/tea-audit.log and follows TeaConfig.auditLog. */
    public RpcDispatcher(TickQueue tickQueue) {
        this(tickQueue, Paths.get("logs", "tea-audit.log"), () -> TeaConfig.auditLog);
    }

    /** Testable constructor with injectable audit path and enabled flag. */
    public RpcDispatcher(TickQueue tickQueue, Path auditFile, BooleanSupplier auditEnabled) {
        if (tickQueue == null) {
            throw new NullPointerException("tickQueue");
        }
        this.tickQueue = tickQueue;
        this.audit = new AuditLogger(auditFile, auditEnabled);
    }

    @Override
    public void register(String method, RpcMethod implementation) {
        if (method == null || method.isEmpty()) {
            throw new IllegalArgumentException("method name must not be empty");
        }
        if (implementation == null) {
            throw new NullPointerException("implementation");
        }
        methods.put(method, implementation);
    }

    /** Convenience helper for the lead wiring: registers all methods of an API module. */
    public void registerModule(ApiModule module) {
        if (module == null) {
            throw new NullPointerException("module");
        }
        module.register(this);
    }

    public void registerConnection(RpcConnection connection) {
        if (connection != null) {
            connections.put(connection.connectionId(), connection);
        }
    }

    public void removeConnection(String connectionId) {
        if (connectionId != null) {
            connections.remove(connectionId);
        }
    }

    public int connectionCount() {
        return connections.size();
    }

    TickQueue tickQueue() {
        return tickQueue;
    }

    /**
     * Entry point for a complete text frame received from a client. Never throws.
     */
    public void handleFrame(RpcConnection connection, String text) {
        if (connection == null) {
            return;
        }
        try {
            processFrame(connection, text);
        } catch (Throwable t) {
            LOG.error("Unexpected error in TEA RPC dispatcher", t);
            try {
                audit.log(connection.connectionId(), "-", "-", "error " + INTERNAL_ERROR + " Internal error");
                connection.send(buildErrorResponse(null, INTERNAL_ERROR, "Internal error", null));
            } catch (Throwable ignored) {
                // Never propagate dispatcher failures into the network thread.
            }
        }
    }

    private void processFrame(RpcConnection connection, String text) {
        JsonElement root;
        try {
            if (text == null || text.trim()
                .isEmpty()) {
                throw new JsonSyntaxException("empty frame");
            }
            JsonReader reader = new JsonReader(new StringReader(text));
            reader.setLenient(false);
            root = new JsonParser().parse(reader);
            if (reader.peek() != JsonToken.END_DOCUMENT) {
                throw new JsonSyntaxException("trailing data");
            }
        } catch (IOException | RuntimeException e) {
            LOG.debug("Invalid JSON frame from connection " + connection.connectionId() + ": " + e.getMessage());
            audit.log(connection.connectionId(), "-", "-", "error " + PARSE_ERROR + " Parse error");
            connection.send(buildErrorResponse(null, PARSE_ERROR, "Parse error", null));
            return;
        }

        if (root == null || !root.isJsonObject()) {
            String connId = connection.connectionId();
            audit.log(connId, "-", "-", "error " + INVALID_REQUEST + " Invalid Request");
            connection.send(buildErrorResponse(null, INVALID_REQUEST, "Invalid Request", null));
            return;
        }

        JsonObject request = root.getAsJsonObject();
        boolean hasId = request.has("id");
        JsonElement idElement = hasId ? request.get("id") : JsonNull.INSTANCE;
        boolean validId = !hasId || isValidId(idElement);
        JsonElement responseId = hasId && validId ? idElement : JsonNull.INSTANCE;

        JsonElement methodElement = request.get("method");
        if (methodElement == null || !methodElement.isJsonPrimitive()
            || !methodElement.getAsJsonPrimitive()
                .isString()
            || methodElement.getAsString()
                .isEmpty()) {
            String connId = connection.connectionId();
            audit.log(connId, "-", paramsSummary(request), "error " + INVALID_REQUEST + " Invalid Request");
            connection.send(buildErrorResponse(responseId, INVALID_REQUEST, "Invalid Request", null));
            return;
        }
        String methodName = methodElement.getAsString();

        if (!validId) {
            String connId = connection.connectionId();
            audit.log(connId, methodName, paramsSummary(request), "error " + INVALID_REQUEST + " Invalid Request");
            connection.send(buildErrorResponse(null, INVALID_REQUEST, "Invalid Request", null));
            return;
        }

        JsonElement paramsElement = request.get("params");
        JsonObject params;
        if (paramsElement == null || paramsElement.isJsonNull()) {
            params = new JsonObject();
        } else if (paramsElement.isJsonObject()) {
            params = paramsElement.getAsJsonObject();
        } else {
            String connId = connection.connectionId();
            audit.log(connId, methodName, compact(paramsElement), "error " + INVALID_PARAMS + " Invalid params");
            if (hasId) {
                connection
                    .send(buildErrorResponse(responseId, INVALID_PARAMS, "Invalid params: expected object", null));
            }
            return;
        }

        String summary = compact(params);
        RpcMethod method = methods.get(methodName);
        if (method == null) {
            String connId = connection.connectionId();
            audit.log(connId, methodName, summary, "error " + METHOD_NOT_FOUND + " Method not found");
            if (hasId) {
                connection.send(buildErrorResponse(responseId, METHOD_NOT_FOUND, "Method not found", null));
            }
            return;
        }

        final JsonElement requestId = responseId;
        final boolean expectResponse = hasId;
        tickQueue
            .submit(() -> executeRequest(connection, methodName, method, params, requestId, expectResponse, summary));
    }

    private void executeRequest(RpcConnection connection, String methodName, RpcMethod method, JsonObject params,
        JsonElement id, boolean expectResponse, String paramsSummary) {
        long started = System.nanoTime();
        Object result;
        try {
            result = method.invoke(params, connection);
        } catch (Throwable t) {
            logSlowRpc(connection, methodName, paramsSummary, started);
            completeError(connection, methodName, paramsSummary, id, expectResponse, t);
            return;
        }
        if (result instanceof CompletionStage) {
            CompletionStage<?> stage = (CompletionStage<?>) result;
            try {
                stage.whenComplete((value, error) -> {
                    if (error != null) {
                        completeError(connection, methodName, paramsSummary, id, expectResponse, error);
                    } else {
                        completeSuccess(connection, methodName, paramsSummary, id, expectResponse, value);
                    }
                });
            } catch (Throwable t) {
                completeError(connection, methodName, paramsSummary, id, expectResponse, t);
            }
        } else {
            logSlowRpc(connection, methodName, paramsSummary, started);
            completeSuccess(connection, methodName, paramsSummary, id, expectResponse, result);
        }
    }

    private static void logSlowRpc(RpcConnection connection, String methodName, String paramsSummary, long started) {
        long elapsed = System.nanoTime() - started;
        if (elapsed >= SLOW_RPC_WARN_NANOS) {
            LOG.warn(
                "TEA slow RPC {} on {} took {} ms params={}",
                methodName,
                connection.connectionId(),
                String.format("%.1f", Double.valueOf(elapsed / 1000000.0)),
                paramsSummary);
        }
    }

    private void completeSuccess(RpcConnection connection, String methodName, String paramsSummary, JsonElement id,
        boolean expectResponse, Object result) {
        try {
            if (expectResponse) {
                JsonObject response = buildResultResponse(id, result);
                audit.log(connection.connectionId(), methodName, paramsSummary, "ok");
                connection.send(response);
            } else {
                audit.log(connection.connectionId(), methodName, paramsSummary, "ok");
            }
        } catch (Throwable t) {
            completeError(connection, methodName, paramsSummary, id, expectResponse, t);
        }
    }

    private void completeError(RpcConnection connection, String methodName, String paramsSummary, JsonElement id,
        boolean expectResponse, Throwable throwable) {
        Throwable cause = unwrap(throwable);
        ErrorInfo info = mapError(cause);
        if (!(cause instanceof RpcException) && !(cause instanceof TeaException)) {
            LOG.warn("TEA RPC method " + methodName + " failed on connection " + connection.connectionId(), cause);
        }
        try {
            audit.log(connection.connectionId(), methodName, paramsSummary, "error " + info.code + " " + info.message);
            if (expectResponse) {
                connection.send(buildErrorResponse(id, info.code, info.message, info.data));
            }
        } catch (Throwable t) {
            LOG.error("Failed to send TEA RPC error response", t);
        }
    }

    private static ErrorInfo mapError(Throwable cause) {
        if (cause instanceof RpcException) {
            RpcException rpc = (RpcException) cause;
            String message = rpc.getMessage();
            if (message == null) {
                message = "RPC error " + rpc.code;
            }
            return new ErrorInfo(rpc.code, message, rpc.data);
        }
        if (cause instanceof TeaException) {
            TeaException tea = (TeaException) cause;
            String message = tea.getMessage();
            if (message == null) {
                message = "Application error " + tea.code;
            }
            return new ErrorInfo(tea.code, message, null);
        }
        String message = cause.getMessage();
        if (message == null || message.isEmpty()) {
            message = cause.getClass()
                .getName();
        }
        return new ErrorInfo(INTERNAL_ERROR, message, null);
    }

    private static Throwable unwrap(Throwable throwable) {
        Throwable current = throwable;
        while ((current instanceof CompletionException || current instanceof ExecutionException)
            && current.getCause() != null) {
            current = current.getCause();
        }
        return current;
    }

    private static boolean isValidId(JsonElement id) {
        if (id == null || id.isJsonNull()) {
            return true;
        }
        if (!id.isJsonPrimitive()) {
            return false;
        }
        return id.getAsJsonPrimitive()
            .isString()
            || id.getAsJsonPrimitive()
                .isNumber();
    }

    private static JsonObject buildResultResponse(JsonElement id, Object result) {
        JsonObject response = new JsonObject();
        response.addProperty("jsonrpc", "2.0");
        response.add("id", id == null ? JsonNull.INSTANCE : id);
        if (result == null) {
            response.add("result", JsonNull.INSTANCE);
        } else if (result instanceof JsonElement) {
            response.add("result", (JsonElement) result);
        } else {
            response.add("result", GSON.toJsonTree(result));
        }
        return response;
    }

    private static JsonObject buildErrorResponse(JsonElement id, int code, String message, Object data) {
        JsonObject response = new JsonObject();
        response.addProperty("jsonrpc", "2.0");
        response.add("id", id == null ? JsonNull.INSTANCE : id);
        JsonObject error = new JsonObject();
        error.addProperty("code", code);
        error.addProperty("message", message == null ? "" : message);
        if (data != null) {
            if (data instanceof JsonElement) {
                error.add("data", (JsonElement) data);
            } else {
                error.add("data", GSON.toJsonTree(data));
            }
        }
        response.add("error", error);
        return response;
    }

    private static String paramsSummary(JsonObject request) {
        if (request != null && request.has("params")) {
            return compact(request.get("params"));
        }
        return "-";
    }

    private static String compact(JsonElement element) {
        if (element == null) {
            return "{}";
        }
        try {
            return GSON.toJson(element);
        } catch (RuntimeException e) {
            return "{}";
        }
    }

    private static final class ErrorInfo {

        final int code;
        final String message;
        final Object data;

        ErrorInfo(int code, String message, Object data) {
            this.code = code;
            this.message = message;
            this.data = data;
        }
    }
}
