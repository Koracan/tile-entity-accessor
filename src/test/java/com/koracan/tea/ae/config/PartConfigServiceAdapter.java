package com.koracan.tea.ae.config;

import java.util.LinkedHashMap;
import java.util.Map;

import com.google.gson.JsonObject;
import com.koracan.tea.ae.TestLookups;
import com.koracan.tea.rpc.ApiRegistry;
import com.koracan.tea.rpc.RawRpcMethod;

final class PartConfigServiceAdapter {

    private final Map<String, RawRpcMethod> methods = new LinkedHashMap<String, RawRpcMethod>();
    private final AePartConfigService service;

    PartConfigServiceAdapter(FakePartConfigAccess access) {
        this.service = new AePartConfigService(access);
        AePartConfigApi api = new AePartConfigApi(service, TestLookups.permissive());
        api.register(new ApiRegistry() {

            @Override
            public void register(String method, RawRpcMethod implementation) {
                methods.put(method, implementation);
            }
        });
    }

    JsonObject list(JsonObject params) {
        return invoke("ae.part.list", params);
    }

    JsonObject get(JsonObject params) {
        return invoke("ae.part.get", params);
    }

    JsonObject update(JsonObject params) {
        return invoke("ae.part.update", params);
    }

    AePartConfigService raw() {
        return service;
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
