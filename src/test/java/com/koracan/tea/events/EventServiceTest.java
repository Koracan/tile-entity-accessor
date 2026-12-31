package com.koracan.tea.events;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;

import org.junit.Before;
import org.junit.Test;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.koracan.tea.events.TestFixtures.FakeContext;
import com.koracan.tea.events.TestFixtures.FakeRegistry;
import com.koracan.tea.events.TestFixtures.FakeTickQueue;
import com.koracan.tea.events.TestFixtures.MutableClock;
import com.koracan.tea.rpc.RpcException;

public class EventServiceTest {

    private MutableClock clock;
    private EventLog log;
    private FakeTickQueue tickQueue;
    private EventsApi api;
    private FakeRegistry registry;

    @Before
    public void setUp() {
        clock = new MutableClock(100L);
        log = new EventLog(clock, 128);
        tickQueue = new FakeTickQueue();
        api = new EventsApi(log, tickQueue);
        registry = new FakeRegistry();
        api.register(registry);
    }

    @Test
    public void registersEventMethods() {
        assertTrue(registry.methods.containsKey("events.subscribe"));
        assertTrue(registry.methods.containsKey("events.unsubscribe"));
        assertTrue(registry.methods.containsKey("events.poll"));
        assertEquals(3, registry.methods.size());
        EventLog otherLog = new EventLog(clock, 8);
        new EventService(otherLog, null);
        new EventService(otherLog);
    }

    @Test
    public void subscribePushMatchesTypesAndHandlesThroughNotify() throws Exception {
        FakeContext byType = new FakeContext("c1");
        FakeContext byHandle = new FakeContext("c2");
        FakeContext all = new FakeContext("c3");
        FakeContext none = new FakeContext("c4");

        assertTrue(ok(call("events.subscribe", json("{\"types\":[\"machine.state\"]}"), byType)));
        assertTrue(ok(call("events.subscribe", json("{\"handles\":[\"m2\"]}"), byHandle)));
        assertTrue(ok(call("events.subscribe", json("{}"), all)));

        log.publish("machine.state", data(1), "m1");
        assertEquals(1, byType.notifications.size());
        assertEquals("event", byType.notifications.get(0).method);
        Event first = log.poll(0L, null, null, 10)
            .get(0);
        assertEquals(EventViews.toJson(first), byType.notifications.get(0).params);
        assertEquals(0, byHandle.notifications.size());
        assertEquals(1, all.notifications.size());
        assertEquals(0, none.notifications.size());

        clock.tick = 101L;
        log.publish("job.state", data(2), "m2");
        assertEquals(1, byType.notifications.size());
        assertEquals(1, byHandle.notifications.size());
        assertEquals(2, all.notifications.size());
        assertEquals(0, none.notifications.size());

        log.publish("machine.state", data(3), "m2");
        assertEquals(2, byType.notifications.size());
        assertEquals(2, byHandle.notifications.size());
        assertEquals(3, all.notifications.size());
        assertEquals(0, none.notifications.size());
    }

    @Test
    public void subscribeReplacesPreviousSubscriptionAndUnsubscribeClears() throws Exception {
        FakeContext ctx = new FakeContext("c1");
        call("events.subscribe", json("{\"types\":[\"a\"]}"), ctx);
        log.publish("a", emptyData());
        assertEquals(1, ctx.notifications.size());

        assertTrue(ok(call("events.subscribe", json("{\"types\":[\"b\"]}"), ctx)));
        log.publish("a", emptyData());
        assertEquals(1, ctx.notifications.size());
        log.publish("b", emptyData());
        assertEquals(2, ctx.notifications.size());

        assertTrue(ok(call("events.unsubscribe", json("{}"), ctx)));
        log.publish("b", emptyData());
        assertEquals(2, ctx.notifications.size());

        call("events.subscribe", json("{\"types\":[],\"handles\":[]}"), ctx);
        log.publish("anything", emptyData());
        assertEquals(3, ctx.notifications.size());
    }

    @Test
    public void closedConnectionStopsReceivingPushNotifications() throws Exception {
        FakeContext ctx = new FakeContext("c1");
        call("events.subscribe", json("{\"types\":[\"a\"]}"), ctx);
        log.publish("a", emptyData());
        assertEquals(1, ctx.notifications.size());

        ctx.close();
        log.publish("a", emptyData());
        assertEquals(1, ctx.notifications.size());
    }

    @Test
    public void pollImmediateWithExplicitAfterAndFiltering() throws Exception {
        FakeContext ctx = new FakeContext("c1");
        log.publish("machine.state", data(1), "m1");
        clock.tick = 101L;
        log.publish("job.state", data(2));
        clock.tick = 102L;
        log.publish("machine.state", data(3), "m2");

        JsonObject all = immediate(call("events.poll", json("{\"after\":0}"), ctx));
        JsonArray events = all.getAsJsonArray("events");
        assertEquals(3, events.size());
        assertEquals(
            1L,
            events.get(0)
                .getAsJsonObject()
                .get("seq")
                .getAsLong());
        assertEquals(
            "machine.state",
            events.get(0)
                .getAsJsonObject()
                .get("type")
                .getAsString());
        assertEquals(
            100L,
            events.get(0)
                .getAsJsonObject()
                .get("tick")
                .getAsLong());
        assertEquals(
            "m1",
            events.get(0)
                .getAsJsonObject()
                .getAsJsonArray("handles")
                .get(0)
                .getAsString());
        assertEquals(
            EventPayloads.toJson(data(1)),
            events.get(0)
                .getAsJsonObject()
                .getAsJsonObject("data"));
        assertEquals(
            2L,
            events.get(1)
                .getAsJsonObject()
                .get("seq")
                .getAsLong());
        assertEquals(
            0,
            events.get(1)
                .getAsJsonObject()
                .getAsJsonArray("handles")
                .size());
        assertEquals(
            3L,
            events.get(2)
                .getAsJsonObject()
                .get("seq")
                .getAsLong());
        assertEquals(
            3L,
            all.get("nextSeq")
                .getAsLong());
        assertFalse(
            all.get("timedOut")
                .getAsBoolean());

        JsonObject filtered = immediate(call("events.poll", json("{\"after\":1,\"types\":[\"machine.state\"]}"), ctx));
        assertEquals(
            1,
            filtered.getAsJsonArray("events")
                .size());
        assertEquals(
            3L,
            filtered.getAsJsonArray("events")
                .get(0)
                .getAsJsonObject()
                .get("seq")
                .getAsLong());
        assertEquals(
            3L,
            filtered.get("nextSeq")
                .getAsLong());

        JsonObject none = immediate(call("events.poll", json("{\"after\":3}"), ctx));
        assertEquals(
            0,
            none.getAsJsonArray("events")
                .size());
        assertEquals(
            3L,
            none.get("nextSeq")
                .getAsLong());
        assertFalse(
            none.get("timedOut")
                .getAsBoolean());

        JsonObject limited = immediate(call("events.poll", json("{\"after\":0,\"limit\":2}"), ctx));
        assertEquals(
            2,
            limited.getAsJsonArray("events")
                .size());
        assertEquals(
            2L,
            limited.get("nextSeq")
                .getAsLong());

        JsonObject byHandle = immediate(call("events.poll", json("{\"after\":0,\"handles\":[\"m2\"]}"), ctx));
        assertEquals(
            1,
            byHandle.getAsJsonArray("events")
                .size());
        assertEquals(
            3L,
            byHandle.getAsJsonArray("events")
                .get(0)
                .getAsJsonObject()
                .get("seq")
                .getAsLong());

        JsonObject combined = immediate(
            call("events.poll", json("{\"after\":0,\"types\":[\"machine.state\"],\"handles\":[\"m1\",\"m2\"]}"), ctx));
        assertEquals(
            2,
            combined.getAsJsonArray("events")
                .size());
        assertEquals(
            1L,
            combined.getAsJsonArray("events")
                .get(0)
                .getAsJsonObject()
                .get("seq")
                .getAsLong());
        assertEquals(
            3L,
            combined.getAsJsonArray("events")
                .get(1)
                .getAsJsonObject()
                .get("seq")
                .getAsLong());
        assertEquals(
            3L,
            combined.get("nextSeq")
                .getAsLong());
    }

    @Test
    public void pollOmittedAfterOnlyReturnsEventsNewerThanCall() throws Exception {
        FakeContext ctx = new FakeContext("c1");
        log.publish("a", emptyData());
        JsonObject first = immediate(call("events.poll", json("{}"), ctx));
        assertEquals(
            0,
            first.getAsJsonArray("events")
                .size());
        assertEquals(
            1L,
            first.get("nextSeq")
                .getAsLong());
        assertFalse(
            first.get("timedOut")
                .getAsBoolean());

        log.publish("b", emptyData());
        JsonObject second = immediate(call("events.poll", json("{}"), ctx));
        assertEquals(
            0,
            second.getAsJsonArray("events")
                .size());
        assertEquals(
            2L,
            second.get("nextSeq")
                .getAsLong());

        JsonObject buffered = immediate(call("events.poll", json("{\"after\":1}"), ctx));
        assertEquals(
            1,
            buffered.getAsJsonArray("events")
                .size());
        assertEquals(
            2L,
            buffered.getAsJsonArray("events")
                .get(0)
                .getAsJsonObject()
                .get("seq")
                .getAsLong());
        assertEquals(
            2L,
            buffered.get("nextSeq")
                .getAsLong());

        JsonObject third = immediate(call("events.poll", json("{}"), ctx));
        assertEquals(
            0,
            third.getAsJsonArray("events")
                .size());
        assertEquals(
            2L,
            third.get("nextSeq")
                .getAsLong());
    }

    @Test
    public void pollLimitDefaultsTo100AndCapsAt1000() throws Exception {
        EventLog bigLog = new EventLog(clock, 2048);
        FakeRegistry bigRegistry = new FakeRegistry();
        new EventsApi(bigLog, null).register(bigRegistry);
        for (int i = 0; i < 1100; i++) {
            bigLog.publish("x", emptyData());
        }
        FakeContext ctx = new FakeContext("c1");
        JsonObject defaults = immediate(
            bigRegistry.get("events.poll")
                .invoke(json("{\"after\":0}"), ctx));
        assertEquals(
            100,
            defaults.getAsJsonArray("events")
                .size());
        assertEquals(
            100L,
            defaults.get("nextSeq")
                .getAsLong());

        JsonObject capped = immediate(
            bigRegistry.get("events.poll")
                .invoke(json("{\"after\":0,\"limit\":5000}"), ctx));
        assertEquals(
            1000,
            capped.getAsJsonArray("events")
                .size());
        assertEquals(
            1000L,
            capped.get("nextSeq")
                .getAsLong());

        JsonObject five = immediate(
            bigRegistry.get("events.poll")
                .invoke(json("{\"after\":0,\"limit\":5}"), ctx));
        assertEquals(
            5,
            five.getAsJsonArray("events")
                .size());
        assertEquals(
            5L,
            five.get("nextSeq")
                .getAsLong());
    }

    @Test
    public void pollRejectsInvalidParams() throws Exception {
        FakeContext ctx = new FakeContext("c1");
        String[] invalid = new String[] { "{\"types\":\"machine.state\"}", "{\"types\":[1]}", "{\"handles\":[null]}",
            "{\"after\":\"1\"}", "{\"after\":true}", "{\"limit\":\"5\"}", "{\"limit\":0}", "{\"limit\":-3}",
            "{\"timeoutTicks\":\"10\"}" };
        for (String params : invalid) {
            try {
                call("events.poll", json(params), ctx);
                fail("expected RpcException for " + params);
            } catch (RpcException e) {
                assertEquals("code for " + params, -32602, e.code);
                assertNotNull("message for " + params, e.getMessage());
                assertTrue(
                    e.getMessage()
                        .length() > 0);
            }
        }
        try {
            call("events.subscribe", json("{\"handles\":\"m1\"}"), ctx);
            fail("expected RpcException");
        } catch (RpcException e) {
            assertEquals(-32602, e.code);
        }
    }

    @Test
    public void longPollExpiresAtDeadlineThroughTickTask() throws Exception {
        FakeContext ctx = new FakeContext("c1");
        CompletableFuture<Object> future = future(call("events.poll", json("{\"timeoutTicks\":5}"), ctx));
        assertFalse(future.isDone());

        tickQueue.runTick();
        assertFalse(future.isDone());
        clock.tick = 104L;
        tickQueue.runTick();
        assertFalse(future.isDone());
        clock.tick = 105L;
        tickQueue.runTick();
        assertTrue(future.isDone());

        JsonObject result = (JsonObject) future.get();
        assertEquals(
            0,
            result.getAsJsonArray("events")
                .size());
        assertEquals(
            0L,
            result.get("nextSeq")
                .getAsLong());
        assertTrue(
            result.get("timedOut")
                .getAsBoolean());
        clock.tick = 200L;
        tickQueue.runTick();
    }

    @Test
    public void longPollTimeoutUsesExplicitAfterAsNextSeq() throws Exception {
        FakeContext ctx = new FakeContext("c1");
        log.publish("a", emptyData());
        log.publish("b", emptyData());
        CompletableFuture<Object> future = future(call("events.poll", json("{\"after\":2,\"timeoutTicks\":3}"), ctx));
        assertFalse(future.isDone());
        clock.tick = 103L;
        tickQueue.runTick();
        assertTrue(future.isDone());
        JsonObject result = (JsonObject) future.get();
        assertEquals(
            0,
            result.getAsJsonArray("events")
                .size());
        assertEquals(
            2L,
            result.get("nextSeq")
                .getAsLong());
        assertTrue(
            result.get("timedOut")
                .getAsBoolean());
    }

    @Test
    public void longPollCompletesOnMatchingEventBeforeDeadline() throws Exception {
        FakeContext ctx = new FakeContext("c1");
        CompletableFuture<Object> future = future(
            call("events.poll", json("{\"types\":[\"machine.state\"],\"timeoutTicks\":10}"), ctx));
        assertFalse(future.isDone());

        clock.tick = 102L;
        log.publish("job.state", emptyData());
        assertFalse(future.isDone());
        log.publish("machine.state", data(9), "m1");
        assertTrue(future.isDone());

        JsonObject result = (JsonObject) future.get();
        assertEquals(
            1,
            result.getAsJsonArray("events")
                .size());
        JsonObject event = result.getAsJsonArray("events")
            .get(0)
            .getAsJsonObject();
        assertEquals(
            2L,
            event.get("seq")
                .getAsLong());
        assertEquals(
            "machine.state",
            event.get("type")
                .getAsString());
        assertEquals(
            102L,
            event.get("tick")
                .getAsLong());
        assertEquals(
            "m1",
            event.getAsJsonArray("handles")
                .get(0)
                .getAsString());
        assertEquals(EventPayloads.toJson(data(9)), event.getAsJsonObject("data"));
        assertEquals(
            2L,
            result.get("nextSeq")
                .getAsLong());
        assertFalse(
            result.get("timedOut")
                .getAsBoolean());

        clock.tick = 200L;
        tickQueue.runTick();
    }

    @Test
    public void closingConnectionCompletesPendingWaiterAsTimeout() throws Exception {
        FakeContext ctx = new FakeContext("c1");
        CompletableFuture<Object> future = future(call("events.poll", json("{\"timeoutTicks\":100}"), ctx));
        assertFalse(future.isDone());
        ctx.close();
        assertTrue(future.isDone());
        JsonObject result = (JsonObject) future.get();
        assertEquals(
            0,
            result.getAsJsonArray("events")
                .size());
        assertEquals(
            0L,
            result.get("nextSeq")
                .getAsLong());
        assertTrue(
            result.get("timedOut")
                .getAsBoolean());
        clock.tick = 500L;
        tickQueue.runTick();
    }

    @Test
    public void closeHookIsSharedBetweenSubscriptionAndWaiter() throws Exception {
        FakeContext ctx = new FakeContext("c1");
        call("events.subscribe", json("{\"types\":[\"a\"]}"), ctx);
        CompletableFuture<Object> future = future(call("events.poll", json("{\"timeoutTicks\":10}"), ctx));
        assertFalse(future.isDone());
        ctx.close();
        assertTrue(future.isDone());
        log.publish("a", emptyData());
        assertEquals(0, ctx.notifications.size());
    }

    @Test
    public void waitersOnDifferentConnectionsAreIndependent() throws Exception {
        FakeContext ctx1 = new FakeContext("c1");
        FakeContext ctx2 = new FakeContext("c2");
        CompletableFuture<Object> f1 = future(
            call("events.poll", json("{\"types\":[\"a\"],\"timeoutTicks\":10}"), ctx1));
        CompletableFuture<Object> f2 = future(
            call("events.poll", json("{\"types\":[\"b\"],\"timeoutTicks\":10}"), ctx2));

        clock.tick = 103L;
        log.publish("a", emptyData());
        assertTrue(f1.isDone());
        assertFalse(f2.isDone());
        assertEquals(
            "a",
            ((JsonObject) f1.get()).getAsJsonArray("events")
                .get(0)
                .getAsJsonObject()
                .get("type")
                .getAsString());

        clock.tick = 110L;
        tickQueue.runTick();
        assertTrue(f2.isDone());
        assertTrue(
            ((JsonObject) f2.get()).get("timedOut")
                .getAsBoolean());
        assertFalse(
            ((JsonObject) f1.get()).get("timedOut")
                .getAsBoolean());
    }

    @Test
    public void nonPositiveTimeoutReturnsImmediately() throws Exception {
        FakeContext ctx = new FakeContext("c1");
        JsonObject zero = immediate(call("events.poll", json("{\"timeoutTicks\":0}"), ctx));
        assertFalse(
            zero.get("timedOut")
                .getAsBoolean());
        assertEquals(
            0,
            zero.getAsJsonArray("events")
                .size());
        JsonObject negative = immediate(call("events.poll", json("{\"timeoutTicks\":-4}"), ctx));
        assertFalse(
            negative.get("timedOut")
                .getAsBoolean());
        assertEquals(
            0,
            negative.getAsJsonArray("events")
                .size());
    }

    @Test
    public void pollWithTimeoutReturnsBufferedEventsImmediatelyWhenPresent() throws Exception {
        FakeContext ctx = new FakeContext("c1");
        log.publish("a", emptyData());
        JsonObject result = immediate(call("events.poll", json("{\"after\":0,\"timeoutTicks\":50}"), ctx));
        assertEquals(
            1,
            result.getAsJsonArray("events")
                .size());
        assertFalse(
            result.get("timedOut")
                .getAsBoolean());
    }

    @Test(expected = RpcException.class)
    public void subscribeRejectsInvalidTypes() throws Exception {
        call("events.subscribe", json("{\"types\":[\"ok\",5]}"), new FakeContext("c1"));
    }

    private Object call(String method, JsonObject params, FakeContext ctx) throws Exception {
        return registry.get(method)
            .invoke(params, ctx);
    }

    private static JsonObject json(String text) {
        return new JsonParser().parse(text)
            .getAsJsonObject();
    }

    private static Map<String, Object> data(int value) {
        Map<String, Object> data = new LinkedHashMap<String, Object>();
        data.put("value", Integer.valueOf(value));
        return data;
    }

    private static Map<String, Object> emptyData() {
        return new LinkedHashMap<String, Object>();
    }

    private static boolean ok(Object result) {
        return result instanceof JsonObject && ((JsonObject) result).get("ok")
            .getAsBoolean();
    }

    private static JsonObject immediate(Object result) throws Exception {
        if (result instanceof JsonObject) return (JsonObject) result;
        assertTrue("expected CompletionStage, got " + result, result instanceof CompletionStage);
        CompletionStage<?> stage = (CompletionStage<?>) result;
        assertTrue(
            "expected immediate result",
            stage.toCompletableFuture()
                .isDone());
        Object value = stage.toCompletableFuture()
            .get();
        assertTrue("expected JsonObject, got " + value, value instanceof JsonObject);
        return (JsonObject) value;
    }

    @SuppressWarnings("unchecked")
    private static CompletableFuture<Object> future(Object result) {
        if (result instanceof CompletableFuture) return (CompletableFuture<Object>) result;
        assertTrue("expected CompletionStage, got " + result, result instanceof CompletionStage);
        return (CompletableFuture<Object>) ((CompletionStage<Object>) result).toCompletableFuture();
    }
}
