package com.koracan.bea.rpc;

/** Registry mapping JSON-RPC method names to implementations. */
public interface ApiRegistry {

    void register(String method, RpcMethod implementation);
}
