package com.koracan.tea.rpc;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

import org.junit.Test;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.koracan.tea.Tags;
import com.koracan.tea.TeaSettings;

public class SessionApiTest {

    @Test
    public void registerProvidesSessionInfoFields() throws Exception {
        Map<String, RawRpcMethod> methods = new HashMap<>();
        ApiRegistry registry = (name, method) -> methods.put(name, method);
        new SessionApi(() -> 12345L, () -> 3, TeaSettings.defaults()).register(registry);
        assertTrue(methods.containsKey("session.info"));

        JsonObject result = (JsonObject) methods.get("session.info")
            .invoke(new JsonObject(), null);
        assertEquals(
            Tags.VERSION,
            result.get("modVersion")
                .getAsString());
        assertEquals(
            4,
            result.get("protocolVersion")
                .getAsInt());
        assertEquals(
            TeaSettings.defaults().port,
            result.get("port")
                .getAsInt());
        assertEquals(
            12345L,
            result.get("gameTime")
                .getAsLong());
        assertEquals(
            3,
            result.get("connections")
                .getAsInt());
    }

    @Test
    public void suppliersAreQueriedPerRequest() throws Exception {
        AtomicLong gameTime = new AtomicLong(0L);
        AtomicInteger connections = new AtomicInteger(0);
        Map<String, RawRpcMethod> methods = new HashMap<>();
        ApiRegistry registry = (name, method) -> methods.put(name, method);
        new SessionApi(gameTime::get, connections::get, TeaSettings.defaults()).register(registry);
        RawRpcMethod info = methods.get("session.info");

        JsonObject first = (JsonObject) info.invoke(new JsonObject(), null);
        assertEquals(
            0L,
            first.get("gameTime")
                .getAsLong());
        assertEquals(
            0,
            first.get("connections")
                .getAsInt());

        gameTime.set(777L);
        connections.set(2);
        JsonObject second = (JsonObject) info.invoke(new JsonObject(), null);
        assertEquals(
            777L,
            second.get("gameTime")
                .getAsLong());
        assertEquals(
            2,
            second.get("connections")
                .getAsInt());
    }

    @Test
    public void currentGameTimeIsZeroWithoutRunningServer() {
        assertEquals(0L, SessionApi.currentGameTime());
    }

    @Test
    public void sessionInfoWorksThroughDispatcher() {
        FakeTickQueue queue = new FakeTickQueue();
        Path audit = java.nio.file.Paths
            .get(System.getProperty("java.io.tmpdir"), "tea-session-test-" + System.nanoTime() + ".log");
        RpcDispatcher dispatcher = new RpcDispatcher(queue, audit, () -> false);
        List<String> sent = new ArrayList<>();
        RpcConnection connection = new RpcConnection("c1", queue, sent::add);
        dispatcher.registerConnection(connection);
        dispatcher.registerModule(new SessionApi(() -> 999L, dispatcher::connectionCount, TeaSettings.defaults()));
        dispatcher.handleFrame(connection, "{\"jsonrpc\":\"2.0\",\"id\":\"abc\",\"method\":\"session.info\"}");
        queue.runTick();
        assertEquals(1, sent.size());
        JsonObject response = new JsonParser().parse(sent.get(0))
            .getAsJsonObject();
        assertEquals(
            "abc",
            response.get("id")
                .getAsString());
        JsonObject result = response.getAsJsonObject("result");
        assertEquals(
            Tags.VERSION,
            result.get("modVersion")
                .getAsString());
        assertEquals(
            1,
            result.get("connections")
                .getAsInt());
        assertEquals(
            999L,
            result.get("gameTime")
                .getAsLong());
    }
}
