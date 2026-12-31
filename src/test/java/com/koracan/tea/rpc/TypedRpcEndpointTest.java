package com.koracan.tea.rpc;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CompletableFuture;

import org.junit.Test;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.koracan.tea.model.ErrorCodes;

public class TypedRpcEndpointTest {

    private final FakeTickQueue queue = new FakeTickQueue();
    private final List<String> sent = Collections.synchronizedList(new ArrayList<String>());
    private final RpcConnection connection = new RpcConnection("c1", queue, sent::add);
    private final RpcDispatcher dispatcher = new RpcDispatcher(
        queue,
        Paths.get(System.getProperty("java.io.tmpdir"), "tea-typed-test-" + System.nanoTime() + ".log"),
        () -> false,
        ProtocolContract.load());

    public TypedRpcEndpointTest() {
        dispatcher.registerConnection(connection);
    }

    @Test
    public void syncEndpointParsesInvokesAndEncodes() {
        dispatcher.register("items.resolve", new RpcMethod<Query, Result>() {

            @Override
            public Query parse(Params params) {
                return new Query(params.requireNonEmptyString("query"), params.optionalInt("limit", 50));
            }

            @Override
            public Result invoke(Query request, RpcContext ctx) {
                return new Result(request.query, request.limit + 1);
            }

            @Override
            public JsonElement encode(Result result) {
                JsonObject out = new JsonObject();
                out.addProperty("query", result.query);
                out.addProperty("limit", result.limit);
                return out;
            }
        });
        JsonObject response = request(
            "{\"jsonrpc\":\"2.0\",\"id\":1,\"method\":\"items.resolve\",\"params\":{\"query\":\"coal\",\"limit\":7}}");
        JsonObject result = response.getAsJsonObject("result");
        assertEquals(
            "coal",
            result.get("query")
                .getAsString());
        assertEquals(
            8,
            result.get("limit")
                .getAsInt());
    }

    @Test
    public void parseFailureMapsToInvalidParams() {
        dispatcher.register("items.resolve", new RpcMethod<Query, Result>() {

            @Override
            public Query parse(Params params) {
                return new Query(params.requireNonEmptyString("query"), params.optionalInt("limit", 50));
            }

            @Override
            public Result invoke(Query request, RpcContext ctx) {
                return new Result(request.query, request.limit);
            }

            @Override
            public JsonElement encode(Result result) {
                return new JsonObject();
            }
        });
        JsonObject response = request("{\"jsonrpc\":\"2.0\",\"id\":1,\"method\":\"items.resolve\",\"params\":{}}");
        JsonObject error = response.getAsJsonObject("error");
        assertEquals(
            ErrorCodes.INVALID_PARAMS,
            error.get("code")
                .getAsInt());
        assertTrue(
            error.get("message")
                .getAsString()
                .contains("query"));
    }

    @Test
    public void asyncEndpointEncodesCompletedResult() {
        final CompletableFuture<Result> future = new CompletableFuture<Result>();
        dispatcher.register("search", new AsyncRpcMethod<Query, Result>() {

            @Override
            public Query parse(Params params) {
                return new Query(params.optionalString("name", ""), 0);
            }

            @Override
            public java.util.concurrent.CompletionStage<Result> invoke(Query request, RpcContext ctx) {
                return future;
            }

            @Override
            public JsonElement encode(Result result) {
                JsonObject out = new JsonObject();
                out.addProperty("ready", result.limit == 99);
                return out;
            }
        });
        sent.clear();
        dispatcher.handleFrame(
            connection,
            "{\"jsonrpc\":\"2.0\",\"id\":3,\"method\":\"search\",\"params\":{\"name\":\"x\"}}");
        queue.runTick();
        assertTrue(sent.isEmpty());
        future.complete(new Result("x", 99));
        assertEquals(1, sent.size());
        JsonObject response = new JsonParser().parse(sent.get(0))
            .getAsJsonObject();
        assertEquals(
            3,
            response.get("id")
                .getAsInt());
        assertTrue(
            response.getAsJsonObject("result")
                .get("ready")
                .getAsBoolean());
        assertFalse(response.has("error"));
    }

    @Test
    public void asyncEndpointFailureMapsToRpcError() {
        final CompletableFuture<Result> future = new CompletableFuture<Result>();
        dispatcher.register("events.unsubscribe", new AsyncRpcMethod<Query, Result>() {

            @Override
            public Query parse(Params params) {
                return new Query("", 0);
            }

            @Override
            public java.util.concurrent.CompletionStage<Result> invoke(Query request, RpcContext ctx) {
                return future;
            }

            @Override
            public JsonElement encode(Result result) {
                return new JsonObject();
            }
        });
        sent.clear();
        dispatcher.handleFrame(connection, "{\"jsonrpc\":\"2.0\",\"id\":4,\"method\":\"events.unsubscribe\"}");
        queue.runTick();
        future.completeExceptionally(new RpcException(ErrorCodes.BAD_STATE, "busy"));
        assertEquals(1, sent.size());
        JsonObject error = new JsonParser().parse(sent.get(0))
            .getAsJsonObject()
            .getAsJsonObject("error");
        assertEquals(
            ErrorCodes.BAD_STATE,
            error.get("code")
                .getAsInt());
        assertEquals(
            "busy",
            error.get("message")
                .getAsString());
    }

    private JsonObject request(String json) {
        sent.clear();
        dispatcher.handleFrame(connection, json);
        queue.runTick();
        assertEquals(1, sent.size());
        return new JsonParser().parse(sent.get(0))
            .getAsJsonObject();
    }

    private static final class Query {

        final String query;
        final int limit;

        Query(String query, int limit) {
            this.query = query;
            this.limit = limit;
        }
    }

    private static final class Result {

        final String query;
        final int limit;

        Result(String query, int limit) {
            this.query = query;
            this.limit = limit;
        }
    }
}
