package com.koracan.tea.rpc;

public interface ApiRegistry {

    void register(String method, RawRpcMethod implementation);

    default <Q, R> void register(String method, RpcMethod<Q, R> implementation) {
        register(method, RpcAdapters.adapt(implementation));
    }

    default <Q, R> void register(String method, AsyncRpcMethod<Q, R> implementation) {
        register(method, RpcAdapters.adapt(implementation));
    }
}
