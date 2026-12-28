package com.koracan.bea.ae.patterns;

import com.google.gson.JsonObject;
import com.koracan.bea.ae.AeNetworkIndex;
import com.koracan.bea.mc.McWorldGateway;
import com.koracan.bea.model.WorldGateway;
import com.koracan.bea.rpc.ApiModule;
import com.koracan.bea.rpc.ApiRegistry;
import com.koracan.bea.rpc.RpcContext;
import com.koracan.bea.rpc.RpcMethod;

/**
 * AE v2 pattern API module registering {@code ae.providers.list}, {@code ae.patterns.list},
 * {@code ae.patterns.add} and {@code ae.patterns.remove}.
 */
public final class AePatternsApi implements ApiModule {

    private final AePatternsService service;

    public AePatternsApi() {
        this(new AeNetworkIndex(), new McWorldGateway());
    }

    public AePatternsApi(AeNetworkIndex index, WorldGateway gateway) {
        this(new Ae2PatternAccess(index, gateway));
    }

    public AePatternsApi(AePatternAccess access) {
        this(new AePatternsService(access));
    }

    public AePatternsApi(AePatternsService service) {
        if (service == null) throw new IllegalArgumentException("service must not be null");
        this.service = service;
    }

    @Override
    public void register(ApiRegistry registry) {
        registry.register("ae.providers.list", new RpcMethod() {

            @Override
            public Object invoke(JsonObject params, RpcContext ctx) {
                return service.providersList(params);
            }
        });
        registry.register("ae.patterns.list", new RpcMethod() {

            @Override
            public Object invoke(JsonObject params, RpcContext ctx) {
                return service.patternsList(params);
            }
        });
        registry.register("ae.patterns.add", new RpcMethod() {

            @Override
            public Object invoke(JsonObject params, RpcContext ctx) {
                return service.patternsAdd(params);
            }
        });
        registry.register("ae.patterns.remove", new RpcMethod() {

            @Override
            public Object invoke(JsonObject params, RpcContext ctx) {
                return service.patternsRemove(params);
            }
        });
    }
}
