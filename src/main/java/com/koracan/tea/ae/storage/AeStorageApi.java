package com.koracan.tea.ae.storage;

import com.google.gson.JsonObject;
import com.koracan.tea.ae.AeNetworkIndex;
import com.koracan.tea.model.ItemLookup;
import com.koracan.tea.model.WorldGateway;
import com.koracan.tea.rpc.ApiModule;
import com.koracan.tea.rpc.ApiRegistry;
import com.koracan.tea.rpc.RawRpcMethod;
import com.koracan.tea.rpc.RpcContext;

/**
 * AE storage move API module registering only {@code ae.storage.extract} and {@code ae.storage.inject}. List/get are
 * owned by the shared AE API module.
 */
public final class AeStorageApi implements ApiModule {

    private final AeStorageMoveService moves;

    public AeStorageApi(WorldGateway gateway, ItemLookup lookup) {
        this(new AeNetworkIndex(), gateway, lookup);
    }

    public AeStorageApi(AeNetworkIndex index, WorldGateway gateway, ItemLookup lookup) {
        this(new Ae2StorageAccess(index), gateway, lookup);
    }

    public AeStorageApi(AeStorageAccess access, WorldGateway gateway, ItemLookup lookup) {
        this(new AeStorageMoveService(access, gateway, lookup));
    }

    public AeStorageApi(AeStorageMoveService moves) {
        if (moves == null) throw new IllegalArgumentException("moves must not be null");
        this.moves = moves;
    }

    @Override
    public void register(ApiRegistry registry) {
        registry.register("ae.storage.extract", new RawRpcMethod() {

            @Override
            public Object invoke(JsonObject params, RpcContext ctx) {
                return moves.extract(params);
            }
        });
        registry.register("ae.storage.inject", new RawRpcMethod() {

            @Override
            public Object invoke(JsonObject params, RpcContext ctx) {
                return moves.inject(params);
            }
        });
    }
}
