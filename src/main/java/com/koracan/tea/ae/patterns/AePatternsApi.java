package com.koracan.tea.ae.patterns;

import com.google.gson.JsonObject;
import com.koracan.tea.ae.AeNetworkIndex;
import com.koracan.tea.model.ItemLookup;
import com.koracan.tea.model.WorldGateway;
import com.koracan.tea.rpc.ApiModule;
import com.koracan.tea.rpc.ApiRegistry;
import com.koracan.tea.rpc.RawRpcMethod;
import com.koracan.tea.rpc.RpcContext;

/**
 * AE pattern API module registering {@code ae.providers.list}, {@code ae.patterns.list},
 * {@code ae.patterns.add} and {@code ae.patterns.remove}.
 */
public final class AePatternsApi implements ApiModule {

    private final AePatternsService service;

    public AePatternsApi(AeNetworkIndex index, WorldGateway gateway, ItemLookup lookup) {
        this(new Ae2PatternAccess(index, gateway, lookup), lookup);
    }

    public AePatternsApi(AePatternAccess access, ItemLookup lookup) {
        this(new AePatternsService(access, lookup));
    }

    public AePatternsApi(AePatternsService service) {
        if (service == null) throw new IllegalArgumentException("service must not be null");
        this.service = service;
    }

    @Override
    public void register(ApiRegistry registry) {
        registry.register("ae.providers.list", new RawRpcMethod() {

            @Override
            public Object invoke(JsonObject params, RpcContext ctx) {
                return service.providersList(params);
            }
        });
        registry.register("ae.patterns.list", new RawRpcMethod() {

            @Override
            public Object invoke(JsonObject params, RpcContext ctx) {
                return service.patternsList(params);
            }
        });
        registry.register("ae.patterns.add", new RawRpcMethod() {

            @Override
            public Object invoke(JsonObject params, RpcContext ctx) {
                return service.patternsAdd(params);
            }
        });
        registry.register("ae.patterns.remove", new RawRpcMethod() {

            @Override
            public Object invoke(JsonObject params, RpcContext ctx) {
                return service.patternsRemove(params);
            }
        });
    }
}
