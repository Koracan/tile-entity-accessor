package com.koracan.bea.ae.config;

import com.google.gson.JsonObject;
import com.koracan.bea.ae.AeNetworkIndex;
import com.koracan.bea.rpc.ApiModule;
import com.koracan.bea.rpc.ApiRegistry;
import com.koracan.bea.rpc.RpcContext;
import com.koracan.bea.rpc.RpcMethod;

/**
 * AE part configuration API module registering {@code ae.part.list}, {@code ae.part.get} and
 * {@code ae.part.update}. Production wiring: {@code new AePartConfigApi()} or
 * {@code new AePartConfigApi(AeNetworkIndex)}.
 */
public final class AePartConfigApi implements ApiModule {

    private final AePartConfigService service;

    public AePartConfigApi() {
        this(new AeNetworkIndex());
    }

    public AePartConfigApi(AeNetworkIndex index) {
        this(new AePartConfigService(new Ae2PartConfigAccess(index)));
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
        registry.register("ae.part.list", new RpcMethod() {

            @Override
            public Object invoke(JsonObject params, RpcContext ctx) {
                return service.list(params);
            }
        });
        registry.register("ae.part.get", new RpcMethod() {

            @Override
            public Object invoke(JsonObject params, RpcContext ctx) {
                return service.get(params);
            }
        });
        registry.register("ae.part.update", new RpcMethod() {

            @Override
            public Object invoke(JsonObject params, RpcContext ctx) {
                return service.update(params);
            }
        });
    }
}
