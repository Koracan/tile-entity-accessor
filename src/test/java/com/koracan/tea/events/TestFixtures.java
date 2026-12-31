package com.koracan.tea.events;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.LongSupplier;

import com.google.gson.JsonObject;
import com.koracan.tea.rpc.ApiRegistry;
import com.koracan.tea.rpc.RawRpcMethod;
import com.koracan.tea.rpc.RpcContext;
import com.koracan.tea.rpc.TickQueue;

/** Shared small fakes for pure event package tests. */
final class TestFixtures {

    private TestFixtures() {}

    static final class MutableClock implements LongSupplier {

        long tick;

        MutableClock(long initial) {
            this.tick = initial;
        }

        @Override
        public long getAsLong() {
            return tick;
        }
    }

    static final class FakeRegistry implements ApiRegistry {

        final Map<String, RawRpcMethod> methods = new LinkedHashMap<>();

        @Override
        public void register(String method, RawRpcMethod implementation) {
            methods.put(method, implementation);
        }

        RawRpcMethod get(String method) {
            RawRpcMethod m = methods.get(method);
            if (m == null) throw new AssertionError("method not registered: " + method);
            return m;
        }
    }

    static final class FakeTickQueue implements TickQueue {

        final List<Runnable> submitted = new ArrayList<>();
        final List<Runnable> tickTasks = new ArrayList<>();

        @Override
        public void submit(Runnable task) {
            submitted.add(task);
        }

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

    static final class FakeContext implements RpcContext {

        final String id;
        final List<Notification> notifications = new ArrayList<>();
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
        public void notify(String method, JsonObject params) {
            notifications.add(new Notification(method, params));
        }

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

    static final class Notification {

        final String method;
        final JsonObject params;

        Notification(String method, JsonObject params) {
            this.method = method;
            this.params = params;
        }
    }
}
