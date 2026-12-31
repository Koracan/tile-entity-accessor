package com.koracan.tea.events;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.CompletionStage;

import com.google.gson.JsonElement;
import com.koracan.tea.TeaMod;
import com.koracan.tea.model.ErrorCodes;
import com.koracan.tea.rpc.ApiModule;
import com.koracan.tea.rpc.ApiRegistry;
import com.koracan.tea.rpc.AsyncRpcMethod;
import com.koracan.tea.rpc.Params;
import com.koracan.tea.rpc.RpcContext;
import com.koracan.tea.rpc.RpcMethod;
import com.koracan.tea.rpc.TickQueue;

public final class EventsApi implements ApiModule {

    private static final int DEFAULT_LIMIT = 100;
    private static final int MAX_LIMIT = 1000;
    private static final String NOTIFICATION_METHOD = "event";

    private final EventService service;
    private final Map<String, Subscription> subscriptions = new HashMap<String, Subscription>();
    private final Set<String> closeHooks = new HashSet<String>();

    public EventsApi(EventLog log, TickQueue tickQueue) {
        Objects.requireNonNull(log, "log");
        this.service = new EventService(log, tickQueue);
        log.addListener(this::onEvent);
    }

    @Override
    public void register(ApiRegistry registry) {
        registry.register("events.subscribe", new RpcMethod<EventsSubscribeRequest, EventOkResult>() {

            @Override
            public EventsSubscribeRequest parse(Params params) {
                return new EventsSubscribeRequest(
                    params.optionalStringList("types"),
                    params.optionalStringList("handles"));
            }

            @Override
            public EventOkResult invoke(EventsSubscribeRequest request, RpcContext ctx) {
                EventFilter filter = new EventFilter(request.types, request.handles);
                ensureCloseHook(ctx);
                String connectionId = ctx.connectionId();
                subscriptions.put(connectionId, new Subscription(connectionId, ctx, filter));
                return new EventOkResult();
            }

            @Override
            public JsonElement encode(EventOkResult result) {
                return EventViews.okResult();
            }
        });
        registry.register("events.unsubscribe", new RpcMethod<Void, EventOkResult>() {

            @Override
            public Void parse(Params params) {
                return null;
            }

            @Override
            public EventOkResult invoke(Void request, RpcContext ctx) {
                if (ctx != null) subscriptions.remove(ctx.connectionId());
                return new EventOkResult();
            }

            @Override
            public JsonElement encode(EventOkResult result) {
                return EventViews.okResult();
            }
        });
        registry.register("events.poll", new AsyncRpcMethod<EventPollRequest, EventPollResult>() {

            @Override
            public EventPollRequest parse(Params params) {
                return parsePoll(params);
            }

            @Override
            public CompletionStage<EventPollResult> invoke(EventPollRequest request, RpcContext ctx) {
                return service.poll(request, connectionId(ctx), () -> ensureCloseHook(ctx));
            }

            @Override
            public JsonElement encode(EventPollResult result) {
                return EventViews.pollResult(result);
            }
        });
    }

    private static EventPollRequest parsePoll(Params p) {
        Long after = p.optionalLong("after");
        List<String> types = p.optionalStringList("types");
        List<String> handles = p.optionalStringList("handles");
        long limitValue = p.optionalLong("limit", DEFAULT_LIMIT);
        if (limitValue <= 0) throw ErrorCodes.invalidParams("Invalid params: limit must be positive");
        int limit = limitValue > MAX_LIMIT ? MAX_LIMIT : (int) limitValue;
        long timeoutTicks = p.optionalLong("timeoutTicks", 0L);
        return new EventPollRequest(after, types, handles, limit, timeoutTicks < 0 ? 0L : timeoutTicks);
    }

    private void onEvent(Event event) {
        if (subscriptions.isEmpty()) return;
        for (Subscription subscription : new ArrayList<Subscription>(subscriptions.values())) {
            if (subscriptions.get(subscription.connectionId) != subscription) continue;
            if (!subscription.filter.matches(event)) continue;
            try {
                subscription.context.notify(NOTIFICATION_METHOD, EventViews.toJson(event));
            } catch (RuntimeException e) {
                TeaMod.LOG.debug("events: failed to notify connection " + subscription.connectionId, e);
            }
        }
    }

    private void ensureCloseHook(RpcContext ctx) {
        if (ctx == null) return;
        final String connectionId = ctx.connectionId();
        if (closeHooks.add(connectionId)) {
            ctx.onClose(() -> {
                closeHooks.remove(connectionId);
                subscriptions.remove(connectionId);
                service.onConnectionClosed(connectionId);
            });
        }
    }

    private static String connectionId(RpcContext ctx) {
        return ctx == null ? "" : ctx.connectionId();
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
}
