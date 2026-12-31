package com.koracan.tea.rpc;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.function.Consumer;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonObject;

/**
 * Per-connection {@link RpcContext} implementation. Outgoing frames are handed to a transport sink that must be
 * thread-safe (the WebSocket server uses a per-connection outbox + writer thread), so {@link #notify} may be called
 * from any thread. Close callbacks are queued to the server tick thread.
 */
public class RpcConnection implements RpcContext {

    private static final Logger LOG = LogManager.getLogger("tea");
    // Nulls must be serialized explicitly: JSON-RPC requires "id":null and "result":null to be present.
    private static final Gson GSON = new GsonBuilder().serializeNulls()
        .create();

    private final String id;
    private final TickQueue tickQueue;
    private final Consumer<String> textSink;
    private final List<Runnable> closeCallbacks = new ArrayList<>();
    private boolean closed;

    public RpcConnection(String id, TickQueue tickQueue, Consumer<String> textSink) {
        if (id == null) {
            throw new NullPointerException("id");
        }
        if (tickQueue == null) {
            throw new NullPointerException("tickQueue");
        }
        if (textSink == null) {
            throw new NullPointerException("textSink");
        }
        this.id = id;
        this.tickQueue = tickQueue;
        this.textSink = textSink;
    }

    @Override
    public String connectionId() {
        return id;
    }

    @Override
    public void notify(String method, JsonObject params) {
        if (method == null) {
            throw new NullPointerException("method");
        }
        JsonObject message = new JsonObject();
        message.addProperty("jsonrpc", "2.0");
        message.addProperty("method", method);
        if (params != null) {
            message.add("params", params);
        }
        send(message);
    }

    /** Sends a JSON-RPC message object to this connection. Thread-safe and silently ignored after close. */
    void send(JsonObject message) {
        if (message == null) {
            return;
        }
        if (isClosed()) {
            return;
        }
        String json = GSON.toJson(message);
        try {
            textSink.accept(json);
        } catch (RuntimeException e) {
            LOG.debug("Failed to enqueue frame for connection " + id, e);
        }
    }

    @Override
    public void onClose(Runnable callback) {
        if (callback == null) {
            throw new NullPointerException("callback");
        }
        boolean runNow;
        synchronized (this) {
            runNow = closed;
            if (!closed) {
                closeCallbacks.add(callback);
            }
        }
        if (runNow) {
            submitCallbacks(Collections.singletonList(callback));
        }
    }

    /**
     * Marks the connection closed and schedules its close callbacks on the tick thread. Idempotent.
     */
    public void markClosed() {
        List<Runnable> callbacks;
        synchronized (this) {
            if (closed) {
                return;
            }
            closed = true;
            if (closeCallbacks.isEmpty()) {
                return;
            }
            callbacks = new ArrayList<>(closeCallbacks);
            closeCallbacks.clear();
        }
        submitCallbacks(callbacks);
    }

    public boolean isClosed() {
        synchronized (this) {
            return closed;
        }
    }

    private void submitCallbacks(List<Runnable> callbacks) {
        if (callbacks.isEmpty()) {
            return;
        }
        List<Runnable> snapshot = new ArrayList<>(callbacks);
        try {
            boolean accepted = tickQueue.submit(() -> {
                for (Runnable callback : snapshot) {
                    try {
                        callback.run();
                    } catch (Throwable t) {
                        LOG.error("TEA onClose callback failed for connection " + id, t);
                    }
                }
            });
            if (!accepted) {
                LOG.debug("TEA tick queue full; dropped onClose callbacks for connection " + id);
            }
        } catch (RuntimeException e) {
            LOG.debug("Failed to schedule onClose callbacks for connection " + id, e);
        }
    }
}
