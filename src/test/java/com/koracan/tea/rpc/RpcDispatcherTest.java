package com.koracan.tea.rpc;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import com.google.gson.Gson;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.koracan.tea.model.ErrorCodes;
import com.koracan.tea.model.TeaException;

public class RpcDispatcherTest {

    private static final Gson GSON = new Gson();

    @Rule
    public TemporaryFolder tempFolder = new TemporaryFolder();

    private FakeTickQueue queue;
    private Path auditFile;
    private RpcDispatcher dispatcher;
    private List<String> sent;
    private RpcConnection connection;

    @Before
    public void setUp() throws Exception {
        queue = new FakeTickQueue();
        auditFile = tempFolder.getRoot()
            .toPath()
            .resolve("logs")
            .resolve("tea-audit.log");
        dispatcher = new RpcDispatcher(queue, auditFile, () -> true, ProtocolContract.permissive());
        sent = Collections.synchronizedList(new ArrayList<String>());
        connection = new RpcConnection("c1", queue, sent::add);
        dispatcher.registerConnection(connection);
    }

    @After
    public void tearDown() {
        dispatcher.close();
    }

    private JsonObject parse(String json) {
        return new JsonParser().parse(json)
            .getAsJsonObject();
    }

    private List<JsonObject> frames() {
        List<JsonObject> result = new ArrayList<>();
        synchronized (sent) {
            for (String frame : sent) {
                result.add(parse(frame));
            }
        }
        return result;
    }

    private JsonObject request(String json) {
        sent.clear();
        dispatcher.handleFrame(connection, json);
        queue.runTick();
        assertEquals(1, sent.size());
        return parse(sent.get(0));
    }

    private static JsonObject errorOf(JsonObject response) {
        assertTrue("expected error object", response.has("error"));
        return response.getAsJsonObject("error");
    }

    @Test
    public void roundTripInvokesMethodOnTickThreadAndEchoesId() {
        AtomicReference<JsonObject> receivedParams = new AtomicReference<>();
        AtomicReference<Thread> invocationThread = new AtomicReference<>();
        dispatcher.register("echo", (params, ctx) -> {
            receivedParams.set(params);
            invocationThread.set(Thread.currentThread());
            JsonObject result = new JsonObject();
            result.addProperty(
                "value",
                params.get("value")
                    .getAsString());
            return result;
        });

        sent.clear();
        dispatcher.handleFrame(
            connection,
            "{\"jsonrpc\":\"2.0\",\"id\":42,\"method\":\"echo\",\"params\":{\"value\":\"hello\"}}");
        assertTrue("method must not run on network thread", sent.isEmpty());
        assertTrue(receivedParams.get() == null);

        queue.runTick();
        assertEquals(1, sent.size());
        assertNotNull(receivedParams.get());
        assertEquals(
            "hello",
            receivedParams.get()
                .get("value")
                .getAsString());
        assertEquals(Thread.currentThread(), invocationThread.get());

        JsonObject response = parse(sent.get(0));
        assertEquals(
            "2.0",
            response.get("jsonrpc")
                .getAsString());
        assertEquals(
            42,
            response.get("id")
                .getAsInt());
        assertEquals(
            "hello",
            response.getAsJsonObject("result")
                .get("value")
                .getAsString());
        assertFalse(response.has("error"));
    }

    @Test
    public void stringIdAndNullResultRoundTrip() {
        dispatcher.register("nothing", (params, ctx) -> null);
        JsonObject response = request("{\"jsonrpc\":\"2.0\",\"id\":\"req-1\",\"method\":\"nothing\"}");
        assertEquals(
            "req-1",
            response.get("id")
                .getAsString());
        assertTrue(
            response.get("result")
                .isJsonNull());
    }

    @Test
    public void paramsMissingOrNullBecomeEmptyObject() {
        dispatcher.register("echoParams", (params, ctx) -> params);
        JsonObject missing = request("{\"jsonrpc\":\"2.0\",\"id\":1,\"method\":\"echoParams\"}");
        assertTrue(
            missing.getAsJsonObject("result")
                .entrySet()
                .isEmpty());
        JsonObject nullParams = request("{\"jsonrpc\":\"2.0\",\"id\":2,\"method\":\"echoParams\",\"params\":null}");
        assertTrue(
            nullParams.getAsJsonObject("result")
                .entrySet()
                .isEmpty());
        JsonObject emptyParams = request("{\"jsonrpc\":\"2.0\",\"id\":3,\"method\":\"echoParams\",\"params\":{}}");
        assertTrue(
            emptyParams.getAsJsonObject("result")
                .entrySet()
                .isEmpty());
    }

    @Test
    public void notificationInvokesMethodWithoutResponse() {
        AtomicInteger calls = new AtomicInteger();
        dispatcher.register("inc", (params, ctx) -> {
            calls.incrementAndGet();
            return new JsonObject();
        });
        sent.clear();
        dispatcher.handleFrame(connection, "{\"jsonrpc\":\"2.0\",\"method\":\"inc\"}");
        queue.runTick();
        assertEquals(1, calls.get());
        assertTrue(sent.isEmpty());

        dispatcher.handleFrame(connection, "{\"jsonrpc\":\"2.0\",\"method\":\"missing\"}");
        queue.runTick();
        assertTrue(sent.isEmpty());
    }

    @Test
    public void unknownMethodMapsToMethodNotFound() {
        JsonObject response = request("{\"jsonrpc\":\"2.0\",\"id\":7,\"method\":\"nope\",\"params\":{\"a\":1}}");
        assertEquals(
            7,
            response.get("id")
                .getAsInt());
        JsonObject error = errorOf(response);
        assertEquals(
            -32601,
            error.get("code")
                .getAsInt());
        assertEquals(
            "Method not found",
            error.get("message")
                .getAsString());
        assertFalse(error.has("data"));
    }

    @Test
    public void invalidJsonMapsToParseError() {
        for (String bad : new String[] { "not json", "{bad", "", "{} trailing", "{\"a\":" }) {
            JsonObject response = request(bad);
            assertTrue(
                response.get("id")
                    .isJsonNull());
            JsonObject error = errorOf(response);
            assertEquals(
                "input: " + bad,
                -32700,
                error.get("code")
                    .getAsInt());
            assertEquals(
                "Parse error",
                error.get("message")
                    .getAsString());
        }
    }

    @Test
    public void nonObjectAndMissingMethodMapToInvalidRequest() {
        for (String invalid : new String[] { "[]", "123", "\"str\"", "true", "{\"jsonrpc\":\"2.0\",\"id\":7}",
            "{\"jsonrpc\":\"2.0\",\"id\":8,\"method\":123}",
            "{\"jsonrpc\":\"2.0\",\"id\":{\"a\":1},\"method\":\"x\"}" }) {
            JsonObject response = request(invalid);
            JsonObject error = errorOf(response);
            assertEquals(
                "input: " + invalid,
                -32600,
                error.get("code")
                    .getAsInt());
            assertEquals(
                "Invalid Request",
                error.get("message")
                    .getAsString());
        }
        JsonObject missingMethod = request("{\"jsonrpc\":\"2.0\",\"id\":7}");
        assertEquals(
            7,
            missingMethod.get("id")
                .getAsInt());
    }

    @Test
    public void nonObjectParamsMapToInvalidParams() {
        AtomicBoolean invoked = new AtomicBoolean();
        dispatcher.register("p", (params, ctx) -> {
            invoked.set(true);
            return new JsonObject();
        });
        JsonObject response = request("{\"jsonrpc\":\"2.0\",\"id\":5,\"method\":\"p\",\"params\":[1,2]}");
        assertEquals(
            5,
            response.get("id")
                .getAsInt());
        JsonObject error = errorOf(response);
        assertEquals(
            -32602,
            error.get("code")
                .getAsInt());
        assertFalse(invoked.get());
    }

    @Test
    public void exceptionsMapToJsonRpcErrors() {
        JsonObject data = new JsonObject();
        data.addProperty("handle", "c-123");
        dispatcher.register(
            "rpcError",
            (params, ctx) -> { throw new RpcException(ErrorCodes.UNKNOWN_HANDLE, "no such handle", data); });
        dispatcher.register(
            "legacyRpcError",
            (params, ctx) -> { throw new RpcException(ErrorCodes.BAD_STATE, "bad state"); });
        dispatcher
            .register("teaError", (params, ctx) -> { throw new TeaException(ErrorCodes.NOT_FOUND, "missing thing"); });
        dispatcher.register("boom", (params, ctx) -> { throw new RuntimeException("kaboom"); });
        dispatcher.register("checked", (params, ctx) -> { throw new Exception("checked failure"); });
        dispatcher.register("noMessage", (params, ctx) -> { throw new RuntimeException(); });

        JsonObject rpc = errorOf(request("{\"jsonrpc\":\"2.0\",\"id\":1,\"method\":\"rpcError\"}"));
        assertEquals(
            ErrorCodes.UNKNOWN_HANDLE,
            rpc.get("code")
                .getAsInt());
        assertEquals(
            "no such handle",
            rpc.get("message")
                .getAsString());
        assertEquals(
            "c-123",
            rpc.getAsJsonObject("data")
                .get("handle")
                .getAsString());

        JsonObject legacy = errorOf(request("{\"jsonrpc\":\"2.0\",\"id\":2,\"method\":\"legacyRpcError\"}"));
        assertEquals(
            ErrorCodes.BAD_STATE,
            legacy.get("code")
                .getAsInt());
        assertNotNull(
            legacy.get("message")
                .getAsString());
        assertFalse(
            legacy.get("message")
                .getAsString()
                .isEmpty());

        JsonObject tea = errorOf(request("{\"jsonrpc\":\"2.0\",\"id\":3,\"method\":\"teaError\"}"));
        assertEquals(
            ErrorCodes.NOT_FOUND,
            tea.get("code")
                .getAsInt());
        assertEquals(
            "missing thing",
            tea.get("message")
                .getAsString());
        assertFalse(tea.has("data"));

        JsonObject boom = errorOf(request("{\"jsonrpc\":\"2.0\",\"id\":4,\"method\":\"boom\"}"));
        assertEquals(
            -32603,
            boom.get("code")
                .getAsInt());
        assertEquals(
            "kaboom",
            boom.get("message")
                .getAsString());

        JsonObject checked = errorOf(request("{\"jsonrpc\":\"2.0\",\"id\":5,\"method\":\"checked\"}"));
        assertEquals(
            -32603,
            checked.get("code")
                .getAsInt());
        assertEquals(
            "checked failure",
            checked.get("message")
                .getAsString());

        JsonObject noMessage = errorOf(request("{\"jsonrpc\":\"2.0\",\"id\":6,\"method\":\"noMessage\"}"));
        assertEquals(
            -32603,
            noMessage.get("code")
                .getAsInt());
        assertFalse(
            noMessage.get("message")
                .getAsString()
                .isEmpty());
    }

    @Test
    public void notificationErrorsAreNotSent() {
        dispatcher.register("boom", (params, ctx) -> { throw new RuntimeException("kaboom"); });
        sent.clear();
        dispatcher.handleFrame(connection, "{\"jsonrpc\":\"2.0\",\"method\":\"boom\"}");
        queue.runTick();
        assertTrue(sent.isEmpty());
    }

    @Test
    public void completionStageDefersResponseUntilCompleted() throws Exception {
        CompletableFuture<Object> future = new CompletableFuture<>();
        dispatcher.register("deferred", (params, ctx) -> future);
        sent.clear();
        dispatcher.handleFrame(connection, "{\"jsonrpc\":\"2.0\",\"id\":11,\"method\":\"deferred\"}");
        queue.runTick();
        assertTrue(sent.isEmpty());

        JsonObject payload = new JsonObject();
        payload.addProperty("done", true);
        Thread completer = new Thread(() -> future.complete(payload));
        completer.start();
        completer.join(5000);
        assertEquals(1, sent.size());
        JsonObject response = parse(sent.get(0));
        assertEquals(
            11,
            response.get("id")
                .getAsInt());
        assertTrue(
            response.getAsJsonObject("result")
                .get("done")
                .getAsBoolean());
    }

    @Test
    public void completionStageExceptionIsMapped() {
        CompletableFuture<Object> future = new CompletableFuture<>();
        dispatcher.register("deferredError", (params, ctx) -> future);
        sent.clear();
        dispatcher.handleFrame(connection, "{\"jsonrpc\":\"2.0\",\"id\":12,\"method\":\"deferredError\"}");
        queue.runTick();
        assertTrue(sent.isEmpty());
        future.completeExceptionally(new RpcException(ErrorCodes.BAD_STATE, "bad state", null));
        assertEquals(1, sent.size());
        JsonObject error = errorOf(parse(sent.get(0)));
        assertEquals(
            ErrorCodes.BAD_STATE,
            error.get("code")
                .getAsInt());
        assertEquals(
            "bad state",
            error.get("message")
                .getAsString());
    }

    @Test
    public void alreadyCompletedStageRespondsOnSameTick() {
        dispatcher.register("completed", (params, ctx) -> CompletableFuture.completedFuture("fine"));
        JsonObject response = request("{\"jsonrpc\":\"2.0\",\"id\":13,\"method\":\"completed\"}");
        assertEquals(
            "fine",
            response.get("result")
                .getAsString());
    }

    @Test
    public void methodCanPushNotificationThroughContext() {
        dispatcher.register("notify", (params, ctx) -> {
            ctx.notify("event", params);
            return "ok";
        });
        sent.clear();
        dispatcher.handleFrame(connection, "{\"jsonrpc\":\"2.0\",\"id\":1,\"method\":\"notify\",\"params\":{\"x\":9}}");
        queue.runTick();
        assertEquals(2, sent.size());
        List<JsonObject> messages = frames();
        JsonObject notification = messages.get(0);
        assertEquals(
            "event",
            notification.get("method")
                .getAsString());
        assertEquals(
            9,
            notification.getAsJsonObject("params")
                .get("x")
                .getAsInt());
        assertFalse(notification.has("id"));
        JsonObject response = messages.get(1);
        assertEquals(
            1,
            response.get("id")
                .getAsInt());
        assertEquals(
            "ok",
            response.get("result")
                .getAsString());
    }

    @Test
    public void auditLogRecordsOutcomesTimestampConnectionMethodAndParams() throws Exception {
        dispatcher.register("audit.test", (params, ctx) -> new JsonObject());
        request("{\"jsonrpc\":\"2.0\",\"id\":1,\"method\":\"audit.test\",\"params\":{\"a\":1}}");
        request("{\"jsonrpc\":\"2.0\",\"id\":2,\"method\":\"unknown\",\"params\":{\"b\":2}}");
        request("not json");
        request("{\"jsonrpc\":\"2.0\",\"id\":3,\"method\":\"audit.test\"}");
        dispatcher.flush();

        List<String> lines = Files.readAllLines(auditFile, StandardCharsets.UTF_8);
        assertEquals(4, lines.size());

        String okLine = lines.get(0);
        int firstSep = okLine.indexOf(" | ");
        assertTrue("line must start with a timestamp", firstSep > 10);
        assertTrue(
            okLine.substring(0, firstSep)
                .contains("T"));
        assertTrue(okLine.contains(" | c1 | audit.test | {\"a\":1} | ok"));

        String unknownLine = lines.get(1);
        assertTrue(unknownLine.contains(" | c1 | unknown | {\"b\":2} | error -32601 Method not found"));

        String parseLine = lines.get(2);
        assertTrue(parseLine.contains(" | c1 | - | - | error -32700 Parse error"));

        String emptyParamsLine = lines.get(3);
        assertTrue(emptyParamsLine.contains(" | c1 | audit.test | {} | ok"));
    }

    @Test
    public void auditLogCanBeDisabled() {
        Path disabledFile = tempFolder.getRoot()
            .toPath()
            .resolve("disabled")
            .resolve("tea-audit.log");
        RpcDispatcher quiet = new RpcDispatcher(queue, disabledFile, () -> false, ProtocolContract.permissive());
        List<String> localSent = Collections.synchronizedList(new ArrayList<String>());
        RpcConnection localConnection = new RpcConnection("c9", queue, localSent::add);
        quiet.register("ping", (params, ctx) -> "pong");
        quiet.handleFrame(localConnection, "{\"jsonrpc\":\"2.0\",\"id\":1,\"method\":\"ping\"}");
        queue.runTick();
        assertEquals(1, localSent.size());
        assertFalse(Files.exists(disabledFile));
    }

    @Test
    public void connectionMapTracksConnections() {
        assertEquals(1, dispatcher.connectionCount());
        RpcConnection second = new RpcConnection("c2", queue, json -> {});
        dispatcher.registerConnection(second);
        assertEquals(2, dispatcher.connectionCount());
        dispatcher.removeConnection("c1");
        assertEquals(1, dispatcher.connectionCount());
        dispatcher.removeConnection("missing");
        assertEquals(1, dispatcher.connectionCount());
        dispatcher.removeConnection("c2");
        assertEquals(0, dispatcher.connectionCount());
    }

    @Test
    public void registerModuleRegistersMethods() {
        dispatcher.registerModule(registry -> registry.register("module.method", (params, ctx) -> "yes"));
        JsonObject response = request("{\"jsonrpc\":\"2.0\",\"id\":1,\"method\":\"module.method\"}");
        assertEquals(
            "yes",
            response.get("result")
                .getAsString());
    }

    @Test
    public void unexpectedInternalErrorDoesNotEscapeDispatcher() {
        // Method returning an unserializable object should still produce a response, never throw to the network thread.
        dispatcher.register("weird", (params, ctx) -> new Object() {

            @SuppressWarnings("unused")
            public Object getSelf() {
                return this;
            }
        });
        sent.clear();
        dispatcher.handleFrame(connection, "{\"jsonrpc\":\"2.0\",\"id\":1,\"method\":\"weird\"}");
        queue.runTick();
        assertEquals(1, sent.size());
        JsonElement response = parse(sent.get(0));
        assertTrue(response.isJsonObject());
    }

    @Test
    public void rejectedSubmissionReturnsServerBusyForRequestsAndAuditsNotifications() throws Exception {
        FakeTickQueue limited = new FakeTickQueue(1);
        Path busyAudit = tempFolder.getRoot()
            .toPath()
            .resolve("busy")
            .resolve("tea-audit.log");
        RpcDispatcher busy = new RpcDispatcher(limited, busyAudit, () -> true, ProtocolContract.permissive());
        List<String> frames = Collections.synchronizedList(new ArrayList<String>());
        RpcConnection local = new RpcConnection("c9", limited, frames::add);
        try {
            busy.register("ping", (params, ctx) -> "pong");
            assertTrue(limited.submit(() -> {}));
            busy.handleFrame(local, "{\"jsonrpc\":\"2.0\",\"id\":77,\"method\":\"ping\"}");
            assertEquals(1, frames.size());
            JsonObject response = parse(frames.get(0));
            assertEquals(
                77,
                response.get("id")
                    .getAsInt());
            JsonObject error = errorOf(response);
            assertEquals(
                ErrorCodes.BAD_STATE,
                error.get("code")
                    .getAsInt());
            assertEquals(
                "Server busy",
                error.get("message")
                    .getAsString());

            frames.clear();
            busy.handleFrame(local, "{\"jsonrpc\":\"2.0\",\"method\":\"ping\"}");
            assertTrue(frames.isEmpty());
            busy.flush();
            List<String> lines = Files.readAllLines(busyAudit, StandardCharsets.UTF_8);
            assertEquals(2, lines.size());
            assertTrue(
                lines.get(0)
                    .contains(" | c9 | ping | {} | error -32003 Server busy"));
            assertTrue(
                lines.get(1)
                    .contains(" | c9 | ping | {} | error -32003 Server busy"));
        } finally {
            busy.close();
        }
    }
}
