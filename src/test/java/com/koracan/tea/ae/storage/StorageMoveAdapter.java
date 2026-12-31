package com.koracan.tea.ae.storage;

import java.util.LinkedHashMap;
import java.util.Map;

import com.google.gson.JsonObject;
import com.koracan.tea.model.ItemLookup;
import com.koracan.tea.rpc.ApiRegistry;
import com.koracan.tea.rpc.RawRpcMethod;

final class StorageMoveAdapter {

    private final Map<String, RawRpcMethod> methods = new LinkedHashMap<String, RawRpcMethod>();

    StorageMoveAdapter(FakeStorageAccess access, FakeWorld world) {
        AeStorageApi api = new AeStorageApi(new AeStorageMoveService(access, world), ItemLookup.empty());
        api.register(new ApiRegistry() {

            @Override
            public void register(String method, RawRpcMethod implementation) {
                methods.put(method, implementation);
            }
        });
    }

    JsonObject extract(JsonObject params) {
        return invoke("ae.storage.extract", params);
    }

    JsonObject inject(JsonObject params) {
        return invoke("ae.storage.inject", params);
    }

    private JsonObject invoke(String method, JsonObject params) {
        try {
            return (JsonObject) methods.get(method)
                .invoke(params, null);
        } catch (RuntimeException e) {
            throw e;
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
    }
}
