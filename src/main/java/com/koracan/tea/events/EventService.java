package com.koracan.tea.events;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.CompletableFuture;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.koracan.tea.rpc.ApiModule;
import com.koracan.tea.rpc.ApiRegistry;
import com.koracan.tea.rpc.RpcContext;
import com.koracan.tea.rpc.RpcException;
import com.koracan.tea.rpc.TickQueue;

/**
 * JSON-RPC events API: per-connection subscriptions (pushed as "event" notifications) and long-poll polling.
 * <p>
 * All methods and the {@link #onTick()} callback run on the server tick thread.
 */
public final class EventService implements ApiModule {

    public static final String METHOD_SUBSCRIBE = "events.subscribe";
    public static final String METHOD_UNSUBSCRIBE = "events.unsubscribe";
    public static final String METHOD_POLL = "events.poll";

    private static final int INVALID_PARAMS = -32602;
    private static final int DEFAULT_LIMIT = 100;
    private static final int MAX_LIMIT = 1000;
    private static final String NOTIFICATION_METHOD = "event";

    private final EventLog log;
    private final Map<String, Subscription> subscriptions = new HashMap<>();
    private final List<Waiter> waiters = new ArrayList<>();
    private final Set<String> closeHooksInstalled = new HashSet<>();

    /**
     * Creates the service and registers {@link #onTick()} as a per-tick task on the given queue. Callers that prefer
     * to wire the tick task themselves can pass a null queue or use {@link #EventService(EventLog)} and call
     * {@code tickQueue.addTickTask(service::onTick)}. Repeated onTick calls within the same tick are harmless.
     */
    public EventService(EventLog log, TickQueue tickQueue) {
        this(log);
        if (tickQueue != null) tickQueue.addTickTask(this::onTick);
    }

    /** Creates the service without registering a tick task; call {@link #onTick()} every server tick. */
    public EventService(EventLog log) {
        this.log = Objects.requireNonNull(log, "log");
        log.addListener(this::onEvent);
    }

    @Override
    public void register(ApiRegistry registry) {
        registry.register(METHOD_SUBSCRIBE, this::subscribe);
        registry.register(METHOD_UNSUBSCRIBE, this::unsubscribe);
        registry.register(METHOD_POLL, this::poll);
    }

    /**
     * Called once per server tick. Expires long-poll waiters whose deadline has passed; waiters that receive matching
     * events are completed synchronously from the log listener instead.
     */
    public void onTick() {
        if (waiters.isEmpty()) return;
        long now = log.currentTick();
        for (Waiter waiter : new ArrayList<>(waiters)) {
            if (waiter.done) continue;
            List<Event> found = log.poll(waiter.after, waiter.filter, waiter.limit);
            if (!found.isEmpty()) {
                complete(waiter, found, false);
            } else if (now >= waiter.deadline) {
                complete(waiter, Collections.<Event>emptyList(), true);
            }
        }
    }

    /** events.subscribe {types?, handles?} -> {ok:true}. Replaces this connection's subscription. */
    private Object subscribe(JsonObject params, RpcContext ctx) {
        JsonObject p = params == null ? new JsonObject() : params;
        List<String> types = readStringList(p, "types");
        List<String> handles = readStringList(p, "handles");
        EventFilter filter = new EventFilter(types, handles);
        ensureCloseHook(ctx);
        subscriptions.put(ctx.connectionId(), new Subscription(ctx.connectionId(), ctx, filter));
        return ok();
    }

    /** events.unsubscribe {} -> {ok:true}. Clears this connection's subscription only. */
    private Object unsubscribe(JsonObject params, RpcContext ctx) {
        subscriptions.remove(ctx.connectionId());
        return ok();
    }

    /** events.poll {after?, types?, handles?, limit?, timeoutTicks?} -> result object or long-poll future. */
    private Object poll(JsonObject params, RpcContext ctx) {
        JsonObject p = params == null ? new JsonObject() : params;
        long currentSeq = log.currentSeq();
        long after = hasValue(p, "after") ? requireLong(p, "after") : currentSeq;
        List<String> types = readStringList(p, "types");
        List<String> handles = readStringList(p, "handles");
        int limit = readLimit(p);
        long timeoutTicks = readTimeoutTicks(p);
        EventFilter filter = new EventFilter(types, handles);

        List<Event> found = log.poll(after, filter, limit);
        if (!found.isEmpty() || timeoutTicks <= 0) {
            return pollResult(found, after, false);
        }

        ensureCloseHook(ctx);
        long now = log.currentTick();
        long deadline = timeoutTicks > Long.MAX_VALUE - now ? Long.MAX_VALUE : now + timeoutTicks;
        Waiter waiter = new Waiter(ctx.connectionId(), after, filter, limit, deadline);
        waiters.add(waiter);
        return waiter.future;
    }

    /** Log listener invoked synchronously from {@link EventLog#publish}. */
    private void onEvent(Event event) {
        if (!subscriptions.isEmpty()) {
            for (Subscription subscription : new ArrayList<>(subscriptions.values())) {
                if (subscriptions.get(subscription.connectionId) != subscription) continue;
                if (!subscription.filter.matches(event)) continue;
                try {
                    subscription.context.notify(NOTIFICATION_METHOD, event.toJson());
                } catch (RuntimeException ignored) {
                    // A broken connection must not stop other subscriptions from receiving the event.
                }
            }
        }
        if (!waiters.isEmpty()) {
            for (Waiter waiter : new ArrayList<>(waiters)) {
                if (waiter.done) continue;
                if (event.seq <= waiter.after || !waiter.filter.matches(event)) continue;
                complete(waiter, log.poll(waiter.after, waiter.filter, waiter.limit), false);
            }
        }
    }

    private void complete(Waiter waiter, List<Event> events, boolean timedOut) {
        if (waiter.done) return;
        waiter.done = true;
        waiters.remove(waiter);
        waiter.future.complete(pollResult(events, waiter.after, timedOut));
    }

    /** Registers one close callback per connection the first time the service stores state for it. */
    private void ensureCloseHook(RpcContext ctx) {
        String connectionId = ctx.connectionId();
        if (closeHooksInstalled.add(connectionId)) {
            ctx.onClose(() -> onConnectionClosed(connectionId));
        }
    }

    private void onConnectionClosed(String connectionId) {
        closeHooksInstalled.remove(connectionId);
        subscriptions.remove(connectionId);
        if (!waiters.isEmpty()) {
            for (Waiter waiter : new ArrayList<>(waiters)) {
                if (!waiter.done && connectionId.equals(waiter.connectionId)) {
                    complete(waiter, Collections.<Event>emptyList(), true);
                }
            }
        }
    }

    private static JsonObject ok() {
        JsonObject result = new JsonObject();
        result.addProperty("ok", true);
        return result;
    }

    private static JsonObject pollResult(List<Event> events, long after, boolean timedOut) {
        JsonObject result = new JsonObject();
        JsonArray array = new JsonArray();
        long nextSeq = after;
        for (Event event : events) {
            array.add(event.toJson());
            nextSeq = event.seq;
        }
        result.add("events", array);
        result.addProperty("nextSeq", nextSeq);
        result.addProperty("timedOut", timedOut);
        return result;
    }

    private static boolean hasValue(JsonObject params, String key) {
        return params.has(key) && !params.get(key)
            .isJsonNull();
    }

    private static long requireLong(JsonObject params, String key) {
        JsonElement element = params.get(key);
        if (element == null || !element.isJsonPrimitive()
            || !element.getAsJsonPrimitive()
                .isNumber()) {
            throw invalidParams(key + " must be an integer");
        }
        try {
            return element.getAsLong();
        } catch (NumberFormatException e) {
            throw invalidParams(key + " must be an integer");
        }
    }

    private static List<String> readStringList(JsonObject params, String key) {
        if (!hasValue(params, key)) return null;
        JsonElement element = params.get(key);
        if (!element.isJsonArray()) {
            throw invalidParams(key + " must be an array of strings");
        }
        List<String> values = new ArrayList<>();
        for (JsonElement item : element.getAsJsonArray()) {
            if (item == null || !item.isJsonPrimitive()
                || !item.getAsJsonPrimitive()
                    .isString()) {
                throw invalidParams(key + " must be an array of strings");
            }
            values.add(item.getAsString());
        }
        return values;
    }

    private static int readLimit(JsonObject params) {
        if (!hasValue(params, "limit")) return DEFAULT_LIMIT;
        long limit = requireLong(params, "limit");
        if (limit <= 0) throw invalidParams("limit must be positive");
        return limit > MAX_LIMIT ? MAX_LIMIT : (int) limit;
    }

    private static long readTimeoutTicks(JsonObject params) {
        if (!hasValue(params, "timeoutTicks")) return 0L;
        long timeout = requireLong(params, "timeoutTicks");
        return timeout < 0 ? 0L : timeout;
    }

    private static RpcException invalidParams(String message) {
        return new RpcException(INVALID_PARAMS, "Invalid params: " + message, null);
    }

    private static final class Subscription {

        final String connectionId;
        final RpcContext context;
        final EventFilter filter;

        Subscription(String connectionId, RpcContext context, EventFilter filter) {
            this.connectionId = connectionId;
            this.context = context;
            this.filter = filter;
        }
    }

    private static final class Waiter {

        final String connectionId;
        final long after;
        final EventFilter filter;
        final int limit;
        final long deadline;
        final CompletableFuture<Object> future = new CompletableFuture<>();
        boolean done;

        Waiter(String connectionId, long after, EventFilter filter, int limit, long deadline) {
            this.connectionId = connectionId;
            this.after = after;
            this.filter = filter;
            this.limit = limit;
            this.deadline = deadline;
        }
    }
}
