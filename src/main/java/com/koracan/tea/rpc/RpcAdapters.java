package com.koracan.tea.rpc;

import java.util.concurrent.CompletionStage;

import com.google.gson.JsonElement;
import com.google.gson.JsonNull;
import com.google.gson.JsonObject;

final class RpcAdapters {

    private RpcAdapters() {}

    static <Q, R> RawRpcMethod adapt(final RpcMethod<Q, R> method) {
        if (method == null) throw new NullPointerException("implementation");
        return new RawRpcMethod() {

            @Override
            public Object invoke(JsonObject params, RpcContext ctx) throws Exception {
                Q request = method.parse(Params.of(params));
                R result = method.invoke(request, ctx);
                return normalize(method.encode(result));
            }
        };
    }

    static <Q, R> RawRpcMethod adapt(final AsyncRpcMethod<Q, R> method) {
        if (method == null) throw new NullPointerException("implementation");
        return new RawRpcMethod() {

            @Override
            public Object invoke(JsonObject params, RpcContext ctx) throws Exception {
                Q request = method.parse(Params.of(params));
                CompletionStage<R> stage = method.invoke(request, ctx);
                if (stage == null) throw new NullPointerException("RPC method returned null CompletionStage");
                return stage.thenApply(result -> normalize(method.encode(result)));
            }
        };
    }

    private static JsonElement normalize(JsonElement encoded) {
        return encoded == null ? JsonNull.INSTANCE : encoded;
    }
}
