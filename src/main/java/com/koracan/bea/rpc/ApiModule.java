package com.koracan.bea.rpc;

/** A group of RPC methods that registers itself into the dispatcher. */
public interface ApiModule {

    void register(ApiRegistry registry);
}
