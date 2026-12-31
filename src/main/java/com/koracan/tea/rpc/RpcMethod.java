package com.koracan.tea.rpc;

import com.google.gson.JsonElement;

public interface RpcMethod<Q, R> {

    Q parse(Params params);

    R invoke(Q request, RpcContext ctx) throws Exception;

    JsonElement encode(R result);
}
