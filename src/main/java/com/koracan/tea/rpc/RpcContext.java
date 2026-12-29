package com.koracan.tea.rpc;

import com.google.gson.JsonObject;

/** Per-connection context passed to RPC methods. All callbacks fire on the server tick thread unless noted. */
public interface RpcContext {

    /** Opaque id unique per connection. */
    String connectionId();

    /** Push a server notification (e.g. "event") to this connection. May be called from any thread. */
    void notify(String method, JsonObject params);

    /** Register a callback that runs on the tick thread when the connection closes. */
    void onClose(Runnable callback);
}
