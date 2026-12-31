package com.koracan.tea.ae.craft;

import java.util.function.LongSupplier;

import com.google.gson.JsonObject;
import com.koracan.tea.ae.AeNetworkIndex;
import com.koracan.tea.model.EventSink;
import com.koracan.tea.model.ItemLookup;
import com.koracan.tea.rpc.ApiModule;
import com.koracan.tea.rpc.ApiRegistry;
import com.koracan.tea.rpc.RawRpcMethod;
import com.koracan.tea.rpc.RpcContext;

/**
 * AE crafting API module registering {@code ae.craft.plan}, {@code ae.craft.order}, {@code ae.craft.list},
 * {@code ae.craft.status} and {@code ae.craft.cancel}.
 */
public final class AeCraftApi implements ApiModule {

    private final AeCraftService service;

    public AeCraftApi(EventSink events, LongSupplier gameTime, ItemLookup lookup) {
        this(new AeNetworkIndex(), events, gameTime, lookup);
    }

    public AeCraftApi(AeNetworkIndex index, EventSink events, LongSupplier gameTime, ItemLookup lookup) {
        this(new AeCraftService(new Ae2CraftAccess(index, lookup), events, gameTime, AeCraftTargets.parser(lookup)));
    }

    public AeCraftApi(AeCraftService service) {
        if (service == null) throw new IllegalArgumentException("service must not be null");
        this.service = service;
    }

    @Override
    public void register(ApiRegistry registry) {
        registry.register("ae.craft.plan", new RawRpcMethod() {

            @Override
            public Object invoke(JsonObject params, RpcContext ctx) {
                return service.plan(params);
            }
        });
        registry.register("ae.craft.order", new RawRpcMethod() {

            @Override
            public Object invoke(JsonObject params, RpcContext ctx) {
                return service.order(params);
            }
        });
        registry.register("ae.craft.list", new RawRpcMethod() {

            @Override
            public Object invoke(JsonObject params, RpcContext ctx) {
                return service.list(params);
            }
        });
        registry.register("ae.craft.status", new RawRpcMethod() {

            @Override
            public Object invoke(JsonObject params, RpcContext ctx) {
                return service.status(params);
            }
        });
        registry.register("ae.craft.cancel", new RawRpcMethod() {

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
