package com.koracan.bea.chat;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.google.gson.JsonPrimitive;
import com.koracan.bea.BeaConfig;
import com.koracan.bea.model.ErrorCodes;
import com.koracan.bea.rpc.ApiRegistry;
import com.koracan.bea.rpc.RpcContext;
import com.koracan.bea.rpc.RpcException;
import com.koracan.bea.rpc.RpcMethod;
import com.koracan.bea.rpc.TickQueue;

public class ChatServiceTest {

    private boolean savedEnabled;
    private String savedPrefix;
    private int savedQueueMax;
    private int savedTtl;
    private int savedLease;
    private int savedChunk;
    private int savedMaxLength;

    private long gameTick;
    private long wallNow;
    private FakeGateway gateway;
    private FakeTickQueue tickQueue;
    private ChatService service;
    private FakeRegistry registry;

    @Before
    public void setUp() {
        savedEnabled = BeaConfig.agentChatEnabled;
        savedPrefix = BeaConfig.agentChatReplyPrefix;
        savedQueueMax = BeaConfig.agentChatQueueMax;
        savedTtl = BeaConfig.agentChatQueueTtlSeconds;
        savedLease = BeaConfig.agentChatLeaseTicks;
        savedChunk = BeaConfig.agentChatReplyChunkLength;
        savedMaxLength = BeaConfig.agentChatMaxMessageLength;

        BeaConfig.agentChatEnabled = true;
        BeaConfig.agentChatReplyPrefix = "[Agent]";
        BeaConfig.agentChatQueueMax = 64;
        BeaConfig.agentChatQueueTtlSeconds = 300;
        BeaConfig.agentChatLeaseTicks = 600;
        BeaConfig.agentChatReplyChunkLength = 400;
        BeaConfig.agentChatMaxMessageLength = 512;

        gameTick = 1000L;
        wallNow = 1730000000000L;
        gateway = new FakeGateway();
        tickQueue = new FakeTickQueue();
        service = new ChatService(gateway, tickQueue, () -> gameTick, () -> wallNow);
        registry = new FakeRegistry();
        service.register(registry);
    }

    @After
    public void tearDown() {
        BeaConfig.agentChatEnabled = savedEnabled;
        BeaConfig.agentChatReplyPrefix = savedPrefix;
        BeaConfig.agentChatQueueMax = savedQueueMax;
        BeaConfig.agentChatQueueTtlSeconds = savedTtl;
        BeaConfig.agentChatLeaseTicks = savedLease;
        BeaConfig.agentChatReplyChunkLength = savedChunk;
        BeaConfig.agentChatMaxMessageLength = savedMaxLength;
    }

    @Test
    public void registersMethodsAndTickTask() {
        assertTrue(registry.methods.containsKey("chat.next"));
        assertTrue(registry.methods.containsKey("chat.ack"));
        assertTrue(registry.methods.containsKey("chat.send"));
        assertEquals(3, registry.methods.size());
        assertEquals(1, tickQueue.tickTasks.size());

        FakeTickQueue otherQueue = new FakeTickQueue();
        new ChatService(gateway, null, () -> gameTick, () -> wallNow);
        assertEquals(0, otherQueue.tickTasks.size());
    }

    @Test
    public void enqueueProducesMessageShapeAndNextAckLifecycle() throws Exception {
        ChatPosition pos = new ChatPosition(0, 12.5, 64.0, -3.5);
        ChatMessage queued = service.enqueue("Steve", "uuid-steve", pos, "帮我看下箱子");
        assertEquals("m-1", queued.id);
        assertEquals(1L, queued.seq);
        assertEquals(wallNow, queued.time);
        assertEquals(gameTick, queued.tick);

        FakeContext ctx = new FakeContext("c1");
        JsonObject result = immediate(call("chat.next", json("{\"timeoutTicks\":0}"), ctx));
        assertFalse(
            result.get("timedOut")
                .getAsBoolean());
        JsonArray messages = result.getAsJsonArray("messages");
        assertEquals(1, messages.size());
        JsonObject message = messages.get(0)
            .getAsJsonObject();
        assertEquals(
            "m-1",
            message.get("id")
                .getAsString());
        assertEquals(
            1L,
            message.get("seq")
                .getAsLong());
        assertEquals(
            wallNow,
            message.get("time")
                .getAsLong());
        assertEquals(
            gameTick,
            message.get("tick")
                .getAsLong());
        JsonObject player = message.getAsJsonObject("player");
        assertEquals(
            "Steve",
            player.get("name")
                .getAsString());
        assertEquals(
            "uuid-steve",
            player.get("uuid")
                .getAsString());
        JsonObject jsonPos = message.getAsJsonObject("pos");
        assertEquals(
            0,
            jsonPos.get("dim")
                .getAsInt());
        assertEquals(
            12.5,
            jsonPos.get("x")
                .getAsDouble(),
            0.0);
        assertEquals(
            64.0,
            jsonPos.get("y")
                .getAsDouble(),
            0.0);
        assertEquals(
            -3.5,
            jsonPos.get("z")
                .getAsDouble(),
            0.0);
        assertEquals(
            "帮我看下箱子",
            message.get("text")
                .getAsString());

        // Leased to c1: another connection cannot see or ack it.
        FakeContext other = new FakeContext("c2");
        JsonObject otherResult = immediate(call("chat.next", json("{\"timeoutTicks\":0}"), other));
        assertEquals(
            0,
            otherResult.getAsJsonArray("messages")
                .size());
        assertFalse(
            otherResult.get("timedOut")
                .getAsBoolean());
        assertEquals(0, ack(other, "m-1"));
        assertEquals(0, ack(other, "unknown"));
        assertEquals(1, ack(ctx, "m-1"));
        assertEquals(0, ack(ctx, "m-1"));

        ChatMessage second = service.enqueue("Alex", null, null, "hello");
        assertEquals("m-2", second.id);
        assertEquals(2L, second.seq);
        assertNotNull(second.playerUuid);
        assertNull(second.pos);
        JsonObject secondJson = second.toJson();
        assertFalse(secondJson.has("pos"));
        assertEquals(
            "Alex",
            secondJson.getAsJsonObject("player")
                .get("name")
                .getAsString());
    }

    @Test
    public void nextRespectsLimitAndOrderAndDefaultsToLimit8() throws Exception {
        for (int i = 0; i < 10; i++) {
            service.enqueue("Steve", "uuid", null, "msg" + i);
        }
        FakeContext ctx = new FakeContext("c1");
        JsonObject defaults = immediate(call("chat.next", json("{}"), ctx));
        assertEquals(
            8,
            defaults.getAsJsonArray("messages")
                .size());
        assertEquals(
            "m-1",
            defaults.getAsJsonArray("messages")
                .get(0)
                .getAsJsonObject()
                .get("id")
                .getAsString());
        assertEquals(
            "m-8",
            defaults.getAsJsonArray("messages")
                .get(7)
                .getAsJsonObject()
                .get("id")
                .getAsString());
        JsonObject remaining = immediate(call("chat.next", json("{\"timeoutTicks\":0,\"limit\":3}"), ctx));
        assertEquals(
            2,
            remaining.getAsJsonArray("messages")
                .size());
        assertEquals(
            "m-9",
            remaining.getAsJsonArray("messages")
                .get(0)
                .getAsJsonObject()
                .get("id")
                .getAsString());
        assertEquals(
            "m-10",
            remaining.getAsJsonArray("messages")
                .get(1)
                .getAsJsonObject()
                .get("id")
                .getAsString());
    }

    @Test
    public void invalidParamsAreRejected() throws Exception {
        FakeContext ctx = new FakeContext("c1");
        String[] invalidNext = new String[] { "{\"limit\":\"5\"}", "{\"limit\":0}", "{\"limit\":-2}", "{\"limit\":1.5}",
            "{\"timeoutTicks\":\"10\"}", "{\"timeoutTicks\":true}" };
        for (String params : invalidNext) {
            expectRpcError("chat.next", params, -32602, ctx);
        }
        String[] invalidAck = new String[] { "{}", "{\"ids\":\"m-1\"}", "{\"ids\":[1]}", "{\"ids\":[null]}" };
        for (String params : invalidAck) {
            expectRpcError("chat.ack", params, -32602, ctx);
        }
        String[] invalidSend = new String[] { "{}", "{\"text\":42}", "{\"text\":null}" };
        for (String params : invalidSend) {
            expectRpcError("chat.send", params, -32602, ctx);
        }
        // Empty ids array is valid and acks nothing; non-positive timeout returns immediately.
        assertEquals(0, ack(ctx));
        JsonObject immediate = immediate(call("chat.next", json("{\"timeoutTicks\":-4}"), ctx));
        assertFalse(
            immediate.get("timedOut")
                .getAsBoolean());
        assertEquals(
            0,
            immediate.getAsJsonArray("messages")
                .size());
    }

    @Test
    public void disabledChatReturnsUnsupportedForAllMethods() throws Exception {
        BeaConfig.agentChatEnabled = false;
        FakeContext ctx = new FakeContext("c1");
        expectRpcError("chat.next", "{}", ErrorCodes.UNSUPPORTED, ctx);
        expectRpcError("chat.ack", "{\"ids\":[]}", ErrorCodes.UNSUPPORTED, ctx);
        expectRpcError("chat.send", "{\"text\":\"hi\"}", ErrorCodes.UNSUPPORTED, ctx);
        try {
            service.enqueue("Steve", "uuid", null, "hi");
            fail("expected RpcException");
        } catch (RpcException e) {
            assertEquals(ErrorCodes.UNSUPPORTED, e.code);
            assertTrue(
                e.getMessage()
                    .toLowerCase()
                    .contains("disabled"));
        }
    }

    @Test
    public void enqueueRejectsTooLongEmptyAndQueueFull() throws Exception {
        BeaConfig.agentChatMaxMessageLength = 5;
        RpcException tooLong = expectEnqueueError("Steve", "123456");
        assertEquals(-32602, tooLong.code);
        assertTrue(
            tooLong.getMessage()
                .toLowerCase()
                .contains("too long"));
        assertEquals(1L, service.enqueue("Steve", "uuid", null, "12345").seq);
        assertEquals(-32602, expectEnqueueError("Steve", "").code);
        assertEquals(-32602, expectEnqueueError("Steve", "   ").code);

        BeaConfig.agentChatMaxMessageLength = 512;
        BeaConfig.agentChatQueueMax = 2;
        ChatService fresh = new ChatService(gateway, tickQueue, () -> gameTick, () -> wallNow);
        fresh.enqueue("A", "u", null, "one");
        fresh.enqueue("B", "u", null, "two");
        try {
            fresh.enqueue("C", "u", null, "three");
            fail("expected queue full");
        } catch (RpcException e) {
            assertEquals(ErrorCodes.BAD_STATE, e.code);
            assertTrue(
                e.getMessage()
                    .toLowerCase()
                    .contains("full"));
        }
        FakeRegistry freshRegistry = new FakeRegistry();
        fresh.register(freshRegistry);
        FakeContext ctx = new FakeContext("c1");
        JsonObject first = immediate(
            freshRegistry.get("chat.next")
                .invoke(json("{\"timeoutTicks\":0}"), ctx));
        assertEquals(
            2,
            first.getAsJsonArray("messages")
                .size());
        try {
            fresh.enqueue("C", "u", null, "three");
            fail("leased messages still count toward queue capacity");
        } catch (RpcException e) {
            assertEquals(ErrorCodes.BAD_STATE, e.code);
        }
        JsonObject ackResult = immediate(
            freshRegistry.get("chat.ack")
                .invoke(json("{\"ids\":[\"m-1\"]}"), ctx));
        assertEquals(
            1,
            ackResult.get("acked")
                .getAsInt());
        assertEquals("m-3", fresh.enqueue("C", "u", null, "three").id);
    }

    @Test
    public void ttlExpiresQueuedAndLeasedMessagesAndFreesCapacity() throws Exception {
        BeaConfig.agentChatQueueTtlSeconds = 2;
        BeaConfig.agentChatQueueMax = 1;
        ChatService fresh = new ChatService(gateway, tickQueue, () -> gameTick, () -> wallNow);
        FakeRegistry freshRegistry = new FakeRegistry();
        fresh.register(freshRegistry);
        FakeContext ctx = new FakeContext("c1");
        fresh.enqueue("Steve", "u", null, "expire me");
        wallNow += 1999L;
        tickQueue.runTick();
        JsonObject leased = immediate(
            freshRegistry.get("chat.next")
                .invoke(json("{\"timeoutTicks\":0}"), ctx));
        assertEquals(
            1,
            leased.getAsJsonArray("messages")
                .size());
        // TTL applies to leased messages too.
        wallNow += 1L;
        tickQueue.runTick();
        JsonObject ack = immediate(
            freshRegistry.get("chat.ack")
                .invoke(json("{\"ids\":[\"m-1\"]}"), ctx));
        assertEquals(
            0,
            ack.get("acked")
                .getAsInt());
        JsonObject empty = immediate(
            freshRegistry.get("chat.next")
                .invoke(json("{\"timeoutTicks\":0}"), ctx));
        assertEquals(
            0,
            empty.getAsJsonArray("messages")
                .size());

        // Expired queued messages release queue capacity.
        fresh.enqueue("Steve", "u", null, "queued");
        wallNow += 2000L;
        tickQueue.runTick();
        fresh.enqueue("Steve", "u", null, "fresh");
        JsonObject freshResult = immediate(
            freshRegistry.get("chat.next")
                .invoke(json("{\"timeoutTicks\":0}"), ctx));
        assertEquals(
            1,
            freshResult.getAsJsonArray("messages")
                .size());
        assertEquals(
            "fresh",
            freshResult.getAsJsonArray("messages")
                .get(0)
                .getAsJsonObject()
                .get("text")
                .getAsString());
    }

    @Test
    public void leaseExpiryReturnsMessageToQueueAndWakesWaiter() throws Exception {
        BeaConfig.agentChatLeaseTicks = 5;
        service.enqueue("Steve", "u", null, "hi");
        FakeContext c1 = new FakeContext("c1");
        JsonObject first = immediate(call("chat.next", json("{\"timeoutTicks\":0}"), c1));
        assertEquals(
            1,
            first.getAsJsonArray("messages")
                .size());

        FakeContext c2 = new FakeContext("c2");
        CompletableFuture<Object> waiting = future(call("chat.next", json("{\"timeoutTicks\":20}"), c2));
        assertFalse(waiting.isDone());
        gameTick += 4L;
        tickQueue.runTick();
        assertFalse(waiting.isDone());
        gameTick += 1L;
        tickQueue.runTick();
        assertTrue(waiting.isDone());
        JsonObject reissued = (JsonObject) waiting.get();
        assertFalse(
            reissued.get("timedOut")
                .getAsBoolean());
        assertEquals(
            1,
            reissued.getAsJsonArray("messages")
                .size());
        assertEquals(
            "m-1",
            reissued.getAsJsonArray("messages")
                .get(0)
                .getAsJsonObject()
                .get("id")
                .getAsString());
        assertEquals(0, ack(c1, "m-1"));
        assertEquals(1, ack(c2, "m-1"));

        // Without a waiter the unacked message is simply available to the next caller.
        service.enqueue("Steve", "u", null, "second");
        JsonObject second = immediate(call("chat.next", json("{\"timeoutTicks\":0}"), c1));
        assertEquals(
            1,
            second.getAsJsonArray("messages")
                .size());
        gameTick += 5L;
        tickQueue.runTick();
        JsonObject third = immediate(call("chat.next", json("{\"timeoutTicks\":0}"), c2));
        assertEquals(
            1,
            third.getAsJsonArray("messages")
                .size());
        assertEquals(
            "m-2",
            third.getAsJsonArray("messages")
                .get(0)
                .getAsJsonObject()
                .get("id")
                .getAsString());
    }

    @Test
    public void closeReleasesOwnedLeasesAndCompletesPendingWaiter() throws Exception {
        service.enqueue("Steve", "u", null, "msg");
        FakeContext c1 = new FakeContext("c1");
        JsonObject first = immediate(call("chat.next", json("{\"timeoutTicks\":0}"), c1));
        assertEquals(
            1,
            first.getAsJsonArray("messages")
                .size());
        assertEquals(1, c1.closeCallbacks.size());
        // A second lease on the same connection does not install a duplicate close hook.
        service.enqueue("Steve", "u", null, "msg2");
        immediate(call("chat.next", json("{\"timeoutTicks\":0}"), c1));
        assertEquals(1, c1.closeCallbacks.size());
        c1.close();

        FakeContext c2 = new FakeContext("c2");
        JsonObject released = immediate(call("chat.next", json("{\"timeoutTicks\":0,\"limit\":8}"), c2));
        assertEquals(
            2,
            released.getAsJsonArray("messages")
                .size());
        assertEquals(2, ack(c2, "m-1", "m-2"));

        FakeContext c3 = new FakeContext("c3");
        CompletableFuture<Object> waiting = future(call("chat.next", json("{\"timeoutTicks\":50}"), c3));
        assertFalse(waiting.isDone());
        assertEquals(1, c3.closeCallbacks.size());
        c3.close();
        assertTrue(waiting.isDone());
        JsonObject timedOut = (JsonObject) waiting.get();
        assertEquals(
            0,
            timedOut.getAsJsonArray("messages")
                .size());
        assertTrue(
            timedOut.get("timedOut")
                .getAsBoolean());
    }

    @Test
    public void longPollWakesOnEnqueueAndTimesOutAtDeadline() throws Exception {
        FakeContext c1 = new FakeContext("c1");
        CompletableFuture<Object> waiting = future(call("chat.next", json("{\"timeoutTicks\":10,\"limit\":2}"), c1));
        assertFalse(waiting.isDone());
        gameTick = 1002L;
        service.enqueue("Steve", "u", null, "late");
        assertTrue(waiting.isDone());
        JsonObject result = (JsonObject) waiting.get();
        assertFalse(
            result.get("timedOut")
                .getAsBoolean());
        assertEquals(
            1,
            result.getAsJsonArray("messages")
                .size());
        assertEquals(
            "late",
            result.getAsJsonArray("messages")
                .get(0)
                .getAsJsonObject()
                .get("text")
                .getAsString());
        assertEquals(1, ack(c1, "m-1"));

        // Default timeoutTicks is 100.
        FakeContext c2 = new FakeContext("c2");
        CompletableFuture<Object> defaults = future(call("chat.next", json("{}"), c2));
        assertFalse(defaults.isDone());
        gameTick += 99L;
        tickQueue.runTick();
        assertFalse(defaults.isDone());
        gameTick += 1L;
        tickQueue.runTick();
        assertTrue(defaults.isDone());
        JsonObject timedOut = (JsonObject) defaults.get();
        assertEquals(
            0,
            timedOut.getAsJsonArray("messages")
                .size());
        assertTrue(
            timedOut.get("timedOut")
                .getAsBoolean());
    }

    @Test
    public void multipleWaitersAreWokenInOrder() throws Exception {
        FakeContext c1 = new FakeContext("c1");
        FakeContext c2 = new FakeContext("c2");
        CompletableFuture<Object> w1 = future(call("chat.next", json("{\"timeoutTicks\":10,\"limit\":1}"), c1));
        CompletableFuture<Object> w2 = future(call("chat.next", json("{\"timeoutTicks\":10,\"limit\":1}"), c2));
        service.enqueue("Steve", "u", null, "first");
        service.enqueue("Steve", "u", null, "second");
        assertTrue(w1.isDone());
        assertTrue(w2.isDone());
        assertEquals(
            "first",
            ((JsonObject) w1.get()).getAsJsonArray("messages")
                .get(0)
                .getAsJsonObject()
                .get("text")
                .getAsString());
        assertEquals(
            "second",
            ((JsonObject) w2.get()).getAsJsonArray("messages")
                .get(0)
                .getAsJsonObject()
                .get("text")
                .getAsString());
        assertEquals(1, ack(c1, "m-1"));
        assertEquals(1, ack(c2, "m-2"));
    }

    @Test
    public void sendFormatsStripsCodesChunksAndBroadcasts() throws Exception {
        gateway.players = 2;
        FakeContext ctx = new FakeContext("c1");
        JsonObject result = immediate(call("chat.send", json("{\"text\":\"\u00a7aHello\\n\\n\u00a7bWorld\"}"), ctx));
        assertEquals(
            2,
            result.get("lines")
                .getAsInt());
        assertEquals(
            2,
            result.get("players")
                .getAsInt());
        assertEquals(Arrays.asList("[Agent] Hello", "[Agent] World"), gateway.broadcasts);

        gateway.broadcasts.clear();
        BeaConfig.agentChatReplyPrefix = "Bot";
        BeaConfig.agentChatReplyChunkLength = 5;
        JsonObject chunked = immediate(call("chat.send", json("{\"text\":\"abcdefghij\\r\\nxy\"}"), ctx));
        assertEquals(
            3,
            chunked.get("lines")
                .getAsInt());
        assertEquals(Arrays.asList("Bot abcde", "Bot fghij", "Bot xy"), gateway.broadcasts);

        gateway.broadcasts.clear();
        JsonObject empty = immediate(call("chat.send", json("{\"text\":\"\"}"), ctx));
        assertEquals(
            0,
            empty.get("lines")
                .getAsInt());
        assertEquals(
            2,
            empty.get("players")
                .getAsInt());
        assertEquals(0, gateway.broadcasts.size());

        // No players online still succeeds, with players:0 and no broadcasts.
        gateway.players = 0;
        gateway.broadcasts.clear();
        JsonObject noPlayers = immediate(call("chat.send", json("{\"text\":\"hello\"}"), ctx));
        assertEquals(
            1,
            noPlayers.get("lines")
                .getAsInt());
        assertEquals(
            0,
            noPlayers.get("players")
                .getAsInt());
        assertEquals(0, gateway.broadcasts.size());

        assertEquals("RedBold", ChatService.stripFormattingCodes("\u00a7aRed\u00a7lBold"));
        assertEquals("Tail", ChatService.stripFormattingCodes("\u00a7aTail\u00a7"));
    }

    @Test
    public void enqueueTestOmitsPositionAndSynthesizesUuid() {
        ChatMessage message = service.enqueueTest("Steve", "hello");
        JsonObject json = message.toJson();
        assertFalse(json.has("pos"));
        assertEquals(
            "Steve",
            json.getAsJsonObject("player")
                .get("name")
                .getAsString());
        assertFalse(
            json.getAsJsonObject("player")
                .get("uuid")
                .getAsString()
                .isEmpty());
        ChatMessage second = service.enqueueTest("Steve", "other");
        assertEquals(2L, second.seq);
        assertEquals(message.playerUuid, second.playerUuid);
    }

    // ---------------------------------------------------------------------
    // Helpers
    // ---------------------------------------------------------------------

    private Object call(String method, JsonObject params, FakeContext ctx) throws Exception {
        return registry.get(method)
            .invoke(params, ctx);
    }

    private int ack(FakeContext ctx, String... ids) throws Exception {
        JsonArray array = new JsonArray();
        for (String id : ids) {
            array.add(new JsonPrimitive(id));
        }
        JsonObject params = new JsonObject();
        params.add("ids", array);
        JsonObject result = immediate(call("chat.ack", params, ctx));
        return result.get("acked")
            .getAsInt();
    }

    private RpcException expectRpcError(String method, String params, int code, FakeContext ctx) throws Exception {
        try {
            call(method, json(params), ctx);
            fail("expected RpcException for " + method + " " + params);
            return null;
        } catch (RpcException e) {
            assertEquals("code for " + method + " " + params, code, e.code);
            assertNotNull(e.getMessage());
            assertFalse(
                e.getMessage()
                    .isEmpty());
            return e;
        }
    }

    private RpcException expectEnqueueError(String playerName, String text) {
        try {
            service.enqueue(playerName, "uuid", null, text);
            fail("expected RpcException");
            return null;
        } catch (RpcException e) {
            assertNotNull(e.getMessage());
            assertFalse(
                e.getMessage()
                    .isEmpty());
            return e;
        }
    }

    private static JsonObject json(String text) {
        return new JsonParser().parse(text)
            .getAsJsonObject();
    }

    private static JsonObject immediate(Object result) {
        assertTrue("expected immediate JsonObject, got " + result, result instanceof JsonObject);
        return (JsonObject) result;
    }

    @SuppressWarnings("unchecked")
    private static CompletableFuture<Object> future(Object result) {
        assertTrue("expected CompletableFuture, got " + result, result instanceof CompletableFuture);
        return (CompletableFuture<Object>) result;
    }

    private static final class FakeGateway implements ChatGateway {

        int players;
        final List<String> broadcasts = new ArrayList<>();

        @Override
        public int onlinePlayerCount() {
            return players;
        }

        @Override
        public void broadcast(String line) {
            broadcasts.add(line);
        }
    }

    private static final class FakeTickQueue implements TickQueue {

        final List<Runnable> tickTasks = new ArrayList<>();

        @Override
        public void submit(Runnable task) {}

        @Override
        public void addTickTask(Runnable task) {
            tickTasks.add(task);
        }

        void runTick() {
            for (Runnable task : new ArrayList<>(tickTasks)) {
                task.run();
            }
        }
    }

    private static final class FakeRegistry implements ApiRegistry {

        final Map<String, RpcMethod> methods = new LinkedHashMap<>();

        @Override
        public void register(String method, RpcMethod implementation) {
            methods.put(method, implementation);
        }

        RpcMethod get(String method) {
            RpcMethod m = methods.get(method);
            if (m == null) throw new AssertionError("method not registered: " + method);
            return m;
        }
    }

    private static final class FakeContext implements RpcContext {

        final String id;
        final List<Runnable> closeCallbacks = new ArrayList<>();
        boolean closed;

        FakeContext(String id) {
            this.id = id;
        }

        @Override
        public String connectionId() {
            return id;
        }

        @Override
        public void notify(String method, JsonObject params) {}

        @Override
        public void onClose(Runnable callback) {
            if (closed) {
                callback.run();
                return;
            }
            closeCallbacks.add(callback);
        }

        void close() {
            if (closed) return;
            closed = true;
            for (Runnable callback : new ArrayList<>(closeCallbacks)) {
                callback.run();
            }
        }
    }
}
