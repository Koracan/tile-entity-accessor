package com.koracan.tea.rpc;

import com.google.gson.JsonObject;

/**
 * A JSON-RPC method. invoke() is always called on the server tick thread. Returning a CompletionStage defers the
 * response until the stage completes; use this for long-poll style methods.
 */
public interface RpcMethod {

    Object invoke(JsonObject params, RpcContext ctx) throws Exception;
}
