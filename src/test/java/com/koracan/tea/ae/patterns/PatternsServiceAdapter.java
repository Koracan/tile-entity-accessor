package com.koracan.tea.ae.patterns;

import java.util.LinkedHashMap;
import java.util.Map;

import com.google.gson.JsonObject;
import com.koracan.tea.ae.TestLookups;
import com.koracan.tea.rpc.ApiRegistry;
import com.koracan.tea.rpc.RawRpcMethod;

final class PatternsServiceAdapter {

    private final Map<String, RawRpcMethod> methods = new LinkedHashMap<String, RawRpcMethod>();
    final AePatternsService service;

    PatternsServiceAdapter(FakePatternAccess access) {
        this(new AePatternsService(access, TestLookups.permissive()));
    }

    PatternsServiceAdapter(AePatternsService service) {
        this.service = service;
        AePatternsApi api = new AePatternsApi(service, TestLookups.permissive());
        api.register(new ApiRegistry() {

            @Override
            public void register(String method, RawRpcMethod implementation) {
                methods.put(method, implementation);
            }
        });
    }

    JsonObject providersList(JsonObject params) {
        return invoke("ae.providers.list", params);
    }

    JsonObject patternsList(JsonObject params) {
        return invoke("ae.patterns.list", params);
    }

    JsonObject patternsAdd(JsonObject params) {
        return invoke("ae.patterns.add", params);
    }

    JsonObject patternsRemove(JsonObject params) {
        return invoke("ae.patterns.remove", params);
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
