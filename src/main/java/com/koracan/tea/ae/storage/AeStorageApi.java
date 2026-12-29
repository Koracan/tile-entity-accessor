package com.koracan.tea.ae.storage;

import com.google.gson.JsonObject;
import com.koracan.tea.ae.AeNetworkIndex;
import com.koracan.tea.model.WorldGateway;
import com.koracan.tea.rpc.ApiModule;
import com.koracan.tea.rpc.ApiRegistry;
import com.koracan.tea.rpc.RpcContext;
import com.koracan.tea.rpc.RpcMethod;

/**
 * AE storage move API module registering only {@code ae.storage.extract} and {@code ae.storage.inject}. List/get are
 * owned by the shared AE API module.
 */
public final class AeStorageApi implements ApiModule {

    private final AeStorageMoveService moves;

    /** Runtime wiring constructor: uses a fresh {@link AeNetworkIndex} over the given world gateway. */
    public AeStorageApi(WorldGateway gateway) {
        this(new AeNetworkIndex(), gateway);
    }

    public AeStorageApi(AeNetworkIndex index, WorldGateway gateway) {
        this(new Ae2StorageAccess(index), gateway);
    }

    public AeStorageApi(AeStorageAccess access, WorldGateway gateway) {
        this(new AeStorageMoveService(access, gateway));
    }

    public AeStorageApi(AeStorageMoveService moves) {
        if (moves == null) throw new IllegalArgumentException("moves must not be null");
        this.moves = moves;
    }

    @Override
    public void register(ApiRegistry registry) {
        registry.register("ae.storage.extract", new RpcMethod() {

            @Override
            public Object invoke(JsonObject params, RpcContext ctx) {
                return moves.extract(params);
            }
        });
        registry.register("ae.storage.inject", new RpcMethod() {

            @Override
            public Object invoke(JsonObject params, RpcContext ctx) {
                return moves.inject(params);
            }
        });
    }
}
