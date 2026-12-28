package com.koracan.bea.ae.craft;

import java.util.function.LongSupplier;

import com.google.gson.JsonObject;
import com.koracan.bea.ae.AeNetworkIndex;
import com.koracan.bea.model.EventSink;
import com.koracan.bea.rpc.ApiModule;
import com.koracan.bea.rpc.ApiRegistry;
import com.koracan.bea.rpc.RpcContext;
import com.koracan.bea.rpc.RpcMethod;

/**
 * AE crafting API module registering {@code ae.craft.plan}, {@code ae.craft.order}, {@code ae.craft.list},
 * {@code ae.craft.status} and {@code ae.craft.cancel}.
 */
public final class AeCraftApi implements ApiModule {

    private final AeCraftService service;

    public AeCraftApi(EventSink events, LongSupplier gameTime) {
        this(new AeNetworkIndex(), events, gameTime);
    }

    public AeCraftApi(AeNetworkIndex index, EventSink events, LongSupplier gameTime) {
        this(new AeCraftService(new Ae2CraftAccess(index), events, gameTime));
    }

    public AeCraftApi(AeCraftService service) {
        if (service == null) throw new IllegalArgumentException("service must not be null");
        this.service = service;
    }

    @Override
    public void register(ApiRegistry registry) {
        registry.register("ae.craft.plan", new RpcMethod() {

            @Override
            public Object invoke(JsonObject params, RpcContext ctx) {
                return service.plan(params);
            }
        });
        registry.register("ae.craft.order", new RpcMethod() {

            @Override
            public Object invoke(JsonObject params, RpcContext ctx) {
                return service.order(params);
            }
        });
        registry.register("ae.craft.list", new RpcMethod() {

            @Override
            public Object invoke(JsonObject params, RpcContext ctx) {
                return service.list(params);
            }
        });
        registry.register("ae.craft.status", new RpcMethod() {

            @Override
            public Object invoke(JsonObject params, RpcContext ctx) {
                return service.status(params);
            }
        });
        registry.register("ae.craft.cancel", new RpcMethod() {

            @Override
            public Object invoke(JsonObject params, RpcContext ctx) {
                return service.cancel(params);
            }
        });
    }

    /** Per-tick hook delegating to the service; wire as a tick task. */
    public void onTick() {
        service.onTick();
    }
}
