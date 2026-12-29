package com.koracan.tea.rpc;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.Test;

import com.google.gson.Gson;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

public class RpcConnectionTest {

    private static final Gson GSON = new Gson();

    @Test
    public void notifyBuildsJsonRpcNotification() {
        List<String> sent = Collections.synchronizedList(new ArrayList<String>());
        RpcConnection connection = new RpcConnection("c7", new FakeTickQueue(), sent::add);
        JsonObject params = new JsonObject();
        params.addProperty("seq", 3);
        connection.notify("event", params);
        assertEquals(1, sent.size());
        JsonObject message = new JsonParser().parse(sent.get(0))
            .getAsJsonObject();
        assertEquals(
            "2.0",
            message.get("jsonrpc")
                .getAsString());
        assertEquals(
            "event",
            message.get("method")
                .getAsString());
        assertEquals(
            3,
            message.getAsJsonObject("params")
                .get("seq")
                .getAsInt());
        assertFalse(message.has("id"));
        assertEquals("c7", connection.connectionId());
    }

    @Test
    public void notifyWithoutParamsOmitsParamsField() {
        List<String> sent = Collections.synchronizedList(new ArrayList<String>());
        RpcConnection connection = new RpcConnection("c1", new FakeTickQueue(), sent::add);
        connection.notify("event", null);
        JsonObject message = new JsonParser().parse(sent.get(0))
            .getAsJsonObject();
        assertEquals(
            "event",
            message.get("method")
                .getAsString());
        assertFalse(message.has("params"));
    }

    @Test
    public void notifyIsSafeFromOtherThreads() throws Exception {
        List<String> sent = Collections.synchronizedList(new ArrayList<String>());
        RpcConnection connection = new RpcConnection("c1", new FakeTickQueue(), sent::add);
        int threads = 4;
        int perThread = 50;
        CountDownLatch start = new CountDownLatch(1);
        CountDownLatch done = new CountDownLatch(threads);
        for (int t = 0; t < threads; t++) {
            final int threadIndex = t;
            Thread thread = new Thread(() -> {
                try {
                    start.await(5, TimeUnit.SECONDS);
                    for (int i = 0; i < perThread; i++) {
                        JsonObject params = new JsonObject();
                        params.addProperty("value", threadIndex * perThread + i);
                        connection.notify("event", params);
                    }
                } catch (InterruptedException e) {
                    Thread.currentThread()
                        .interrupt();
                } finally {
                    done.countDown();
                }
            });
            thread.start();
        }
        start.countDown();
        assertTrue(done.await(10, TimeUnit.SECONDS));
        assertEquals(threads * perThread, sent.size());
        java.util.Set<Integer> values = new java.util.HashSet<>();
        synchronized (sent) {
            for (String json : sent) {
                JsonObject message = new JsonParser().parse(json)
                    .getAsJsonObject();
                values.add(
                    message.getAsJsonObject("params")
                        .get("value")
                        .getAsInt());
            }
        }
        assertEquals(threads * perThread, values.size());
    }

    @Test
    public void notifyAfterCloseIsIgnored() {
        List<String> sent = Collections.synchronizedList(new ArrayList<String>());
        RpcConnection connection = new RpcConnection("c1", new FakeTickQueue(), sent::add);
        connection.markClosed();
        assertTrue(connection.isClosed());
        connection.notify("event", new JsonObject());
        assertTrue(sent.isEmpty());
    }

    @Test
    public void notifySwallowsSinkFailures() {
        RpcConnection connection = new RpcConnection(
            "c1",
            new FakeTickQueue(),
            json -> { throw new RuntimeException("sink broke"); });
        connection.notify("event", new JsonObject());
    }

    @Test
    public void onCloseCallbacksRunOnTickThreadAfterMarkClosed() {
        FakeTickQueue queue = new FakeTickQueue();
        RpcConnection connection = new RpcConnection("c1", queue, json -> {});
        List<String> events = new ArrayList<>();
        AtomicInteger failures = new AtomicInteger();
        connection.onClose(() -> {
            events.add("first");
            failures.incrementAndGet();
        });
        connection.onClose(() -> {
            events.add("second");
            failures.incrementAndGet();
        });
        assertTrue(events.isEmpty());
        assertFalse(connection.isClosed());
        connection.markClosed();
        assertTrue(connection.isClosed());
        assertTrue(events.isEmpty());
        queue.runTick();
        assertEquals(java.util.Arrays.asList("first", "second"), events);
        assertEquals(2, failures.get());
    }

    @Test
    public void throwingCloseCallbackDoesNotPreventOthers() {
        FakeTickQueue queue = new FakeTickQueue();
        RpcConnection connection = new RpcConnection("c1", queue, json -> {});
        List<String> events = new ArrayList<>();
        connection.onClose(() -> {
            events.add("before");
            throw new RuntimeException("boom");
        });
        connection.onClose(() -> events.add("after"));
        connection.markClosed();
        queue.runTick();
        assertEquals(java.util.Arrays.asList("before", "after"), events);
    }

    @Test
    public void onCloseRegisteredAfterCloseRunsOnNextTick() {
        FakeTickQueue queue = new FakeTickQueue();
        RpcConnection connection = new RpcConnection("c1", queue, json -> {});
        connection.markClosed();
        List<String> events = new ArrayList<>();
        connection.onClose(() -> events.add("late"));
        assertTrue(events.isEmpty());
        queue.runTick();
        assertEquals(java.util.Arrays.asList("late"), events);
    }

    @Test
    public void markClosedIsIdempotent() {
        FakeTickQueue queue = new FakeTickQueue();
        RpcConnection connection = new RpcConnection("c1", queue, json -> {});
        AtomicInteger calls = new AtomicInteger();
        connection.onClose(calls::incrementAndGet);
        connection.markClosed();
        connection.markClosed();
        queue.runTick();
        assertEquals(1, calls.get());
    }

    @Test
    public void sendResponseJsonIsSerialized() {
        List<String> sent = Collections.synchronizedList(new ArrayList<String>());
        RpcConnection connection = new RpcConnection("c1", new FakeTickQueue(), sent::add);
        JsonObject response = new JsonObject();
        response.addProperty("jsonrpc", "2.0");
        response.addProperty("id", 5);
        response.add("result", new JsonObject());
        connection.send(response);
        String expected = GSON.toJson(response);
        assertEquals(expected, sent.get(0));
        assertNull(
            new JsonParser().parse(sent.get(0))
                .getAsJsonObject()
                .get("error"));
    }
}
