package com.koracan.tea.rpc;

/** A group of RPC methods that registers itself into the dispatcher. */
public interface ApiModule {

    void register(ApiRegistry registry);
}
