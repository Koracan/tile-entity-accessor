package com.koracan.tea.rpc;

import com.google.gson.JsonObject;

public interface RpcContext {

    String connectionId();

    void notify(String method, JsonObject params);

    void onClose(Runnable callback);
}
