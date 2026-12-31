package com.koracan.tea.ae;

import com.google.gson.JsonObject;
import com.koracan.tea.model.ItemLookup;
import com.koracan.tea.rpc.ApiModule;
import com.koracan.tea.rpc.ApiRegistry;
import com.koracan.tea.rpc.RawRpcMethod;
import com.koracan.tea.rpc.RpcContext;

/**
 * AE core API module registering {@code ae.list}, {@code ae.network.get}, {@code ae.network.resolve},
 * {@code ae.storage.list} and {@code ae.storage.get}.
 */
public final class AeApi implements ApiModule {

    private final AeNetworkService networks;
    private final AeStorageService storage;

    public AeApi(ItemLookup lookup) {
        this(new AeNetworkIndex(), lookup);
    }

    public AeApi(AeNetworkIndex index, ItemLookup lookup) {
        this(
            new AeNetworkService(new Ae2NetworkReadAccess(index)),
            new AeStorageService(new Ae2StorageReadAccess(index), lookup));
    }

    public AeApi(AeNetworkReadAccess networkAccess, AeStorageReadAccess storageAccess, ItemLookup lookup) {
        this(new AeNetworkService(networkAccess), new AeStorageService(storageAccess, lookup));
    }

    public AeApi(AeNetworkService networks, AeStorageService storage) {
        if (networks == null) throw new IllegalArgumentException("networks must not be null");
        if (storage == null) throw new IllegalArgumentException("storage must not be null");
        this.networks = networks;
        this.storage = storage;
    }

    @Override
    public void register(ApiRegistry registry) {
        registry.register("ae.list", new RawRpcMethod() {

            @Override
            public Object invoke(JsonObject params, RpcContext ctx) {
                return networks.listNetworks();
            }
        });
        registry.register("ae.network.get", new RawRpcMethod() {

            @Override
            public Object invoke(JsonObject params, RpcContext ctx) {
                return networks.networkGet(params);
            }
        });
        registry.register("ae.network.resolve", new RawRpcMethod() {

            @Override
            public Object invoke(JsonObject params, RpcContext ctx) {
                return networks.networkResolve(params);
            }
        });
        registry.register("ae.storage.list", new RawRpcMethod() {

            @Override
            public Object invoke(JsonObject params, RpcContext ctx) {
                return storage.list(params);
            }
        });
        registry.register("ae.storage.get", new RawRpcMethod() {

            @Override
            public Object invoke(JsonObject params, RpcContext ctx) {
                return storage.get(params);
            }
        });
    }
}
