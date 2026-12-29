package com.koracan.tea.rpc;

/** Registry mapping JSON-RPC method names to implementations. */
public interface ApiRegistry {

    void register(String method, RpcMethod implementation);
}
