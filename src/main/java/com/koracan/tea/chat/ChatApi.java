package com.koracan.tea.chat;

import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.CompletionStage;

import com.google.gson.JsonElement;
import com.koracan.tea.model.ErrorCodes;
import com.koracan.tea.rpc.ApiModule;
import com.koracan.tea.rpc.ApiRegistry;
import com.koracan.tea.rpc.AsyncRpcMethod;
import com.koracan.tea.rpc.Params;
import com.koracan.tea.rpc.RpcContext;
import com.koracan.tea.rpc.RpcMethod;

public final class ChatApi implements ApiModule {

    private static final int DEFAULT_TIMEOUT_TICKS = 100;
    private static final int DEFAULT_LIMIT = 8;

    private final ChatService service;
    private final Set<String> closeHooks = new HashSet<String>();

    public ChatApi(ChatService service) {
        this.service = Objects.requireNonNull(service, "service");
    }

    @Override
    public void register(ApiRegistry registry) {
        registry.register("chat.next", new AsyncRpcMethod<ChatNextRequest, ChatNextResult>() {

            @Override
            public ChatNextRequest parse(Params params) {
                return parseNext(params);
            }

            @Override
            public CompletionStage<ChatNextResult> invoke(ChatNextRequest request, RpcContext ctx) {
                return service.next(request, connectionId(ctx), () -> ensureCloseHook(ctx));
            }

            @Override
            public JsonElement encode(ChatNextResult result) {
                return ChatViews.nextResult(result);
            }
        });
        registry.register("chat.ack", new RpcMethod<ChatAckRequest, ChatAckResult>() {

            @Override
            public ChatAckRequest parse(Params params) {
                return parseAck(params);
            }

            @Override
            public ChatAckResult invoke(ChatAckRequest request, RpcContext ctx) {
                return service.ack(request, connectionId(ctx));
            }

            @Override
            public JsonElement encode(ChatAckResult result) {
                return ChatViews.ackResult(result);
            }
        });
        registry.register("chat.send", new RpcMethod<ChatSendRequest, ChatSendResult>() {

            @Override
            public ChatSendRequest parse(Params params) {
                return parseSend(params);
            }

            @Override
            public ChatSendResult invoke(ChatSendRequest request, RpcContext ctx) {
                return service.send(request);
            }

            @Override
            public JsonElement encode(ChatSendResult result) {
                return ChatViews.sendResult(result);
            }
        });
    }

    private ChatNextRequest parseNext(Params params) {
        service.requireEnabled();
        long limitValue = params.optionalLong("limit", DEFAULT_LIMIT);
        if (limitValue <= 0) throw ErrorCodes.invalidParams("parameter 'limit' must be positive");
        int limit = limitValue > Integer.MAX_VALUE ? Integer.MAX_VALUE : (int) limitValue;
        long timeoutTicks = params.optionalLong("timeoutTicks", DEFAULT_TIMEOUT_TICKS);
        return new ChatNextRequest(limit, timeoutTicks < 0 ? 0L : timeoutTicks);
    }

    private ChatAckRequest parseAck(Params params) {
        service.requireEnabled();
        List<String> ids = params.requireStringList("ids");
        return new ChatAckRequest(ids);
    }

    private ChatSendRequest parseSend(Params params) {
        service.requireEnabled();
        String text = params.requireString("text");
        return new ChatSendRequest(text);
    }

    private static String connectionId(RpcContext ctx) {
        return ctx == null ? "" : ctx.connectionId();
    }

    private void ensureCloseHook(RpcContext ctx) {
        if (ctx == null) return;
        final String connectionId = ctx.connectionId();
        if (closeHooks.add(connectionId)) {
            ctx.onClose(() -> {
                closeHooks.remove(connectionId);
                service.onConnectionClosed(connectionId);
            });
        }
    }
}
