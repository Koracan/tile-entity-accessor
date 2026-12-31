package com.koracan.tea.rpc;

import com.google.gson.JsonObject;

public interface RawRpcMethod {

    Object invoke(JsonObject params, RpcContext ctx) throws Exception;
}
