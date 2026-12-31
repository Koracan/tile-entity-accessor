package com.koracan.tea.ae.config;

import com.google.gson.JsonObject;
import com.koracan.tea.ae.AeNetworkIndex;
import com.koracan.tea.model.ItemLookup;
import com.koracan.tea.rpc.ApiModule;
import com.koracan.tea.rpc.ApiRegistry;
import com.koracan.tea.rpc.RawRpcMethod;
import com.koracan.tea.rpc.RpcContext;

/**
 * AE part configuration API module registering {@code ae.part.list}, {@code ae.part.get} and
 * {@code ae.part.update}.
 */
public final class AePartConfigApi implements ApiModule {

    private final AePartConfigService service;

    public AePartConfigApi(AeNetworkIndex index, ItemLookup lookup) {
        this(new AePartConfigService(new Ae2PartConfigAccess(index, lookup)));
    }

    public AePartConfigApi(AePartConfigAccess access) {
        this(new AePartConfigService(access));
    }

    public AePartConfigApi(AePartConfigService service) {
        if (service == null) throw new IllegalArgumentException("service must not be null");
        this.service = service;
    }

    @Override
    public void register(ApiRegistry registry) {
        registry.register("ae.part.list", new RawRpcMethod() {

            @Override
            public Object invoke(JsonObject params, RpcContext ctx) {
                return service.list(params);
            }
        });
        registry.register("ae.part.get", new RawRpcMethod() {

            @Override
            public Object invoke(JsonObject params, RpcContext ctx) {
                return service.get(params);
            }
        });
        registry.register("ae.part.update", new RawRpcMethod() {

            @Override
            public Object invoke(JsonObject params, RpcContext ctx) {
                return service.update(params);
            }
        });
    }
}
