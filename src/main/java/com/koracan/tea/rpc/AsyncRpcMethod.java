package com.koracan.tea.rpc;

import java.util.concurrent.CompletionStage;

import com.google.gson.JsonElement;

public interface AsyncRpcMethod<Q, R> {

    Q parse(Params params);

    CompletionStage<R> invoke(Q request, RpcContext ctx) throws Exception;

    JsonElement encode(R result);
}
