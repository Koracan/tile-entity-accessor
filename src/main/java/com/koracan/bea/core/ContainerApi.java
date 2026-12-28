package com.koracan.bea.core;

import java.util.Objects;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.koracan.bea.model.BeaException;
import com.koracan.bea.model.WorldGateway;
import com.koracan.bea.rpc.ApiModule;
import com.koracan.bea.rpc.ApiRegistry;
import com.koracan.bea.rpc.RpcContext;
import com.koracan.bea.rpc.RpcException;
import com.koracan.bea.rpc.RpcMethod;

/** JSON-RPC module exposing {@code search}, {@code inspect} and {@code transfer}. */
public final class ContainerApi implements ApiModule {

    private final ContainerService containers;
    private final TransferService transfers;

    public ContainerApi(WorldGateway gateway) {
        Objects.requireNonNull(gateway, "gateway");
        this.containers = new ContainerService(gateway);
        this.transfers = new TransferService(gateway);
    }

    @Override
    public void register(ApiRegistry registry) {
        registry.register("search", new RpcMethod() {

            @Override
            public Object invoke(JsonObject params, RpcContext ctx) {
                return search(params);
            }
        });
        registry.register("inspect", new RpcMethod() {

            @Override
            public Object invoke(JsonObject params, RpcContext ctx) {
                return inspect(params);
            }
        });
        registry.register("transfer", new RpcMethod() {

            @Override
            public Object invoke(JsonObject params, RpcContext ctx) {
                return transfer(params);
            }
        });
    }

    public JsonObject search(JsonObject params) {
        try {
            return containers.search(params);
        } catch (BeaException ex) {
            throw toRpc(ex);
        }
    }

    public JsonObject inspect(JsonObject params) {
        JsonObject p = params == null ? new JsonObject() : params;
        String handle = JsonParams.requireNonEmptyString(p, "handle", "handle");
        boolean nbt = JsonParams.optionalBoolean(p, "nbt", "nbt", false);
        try {
            return containers.inspect(handle, nbt);
        } catch (BeaException ex) {
            throw toRpc(ex);
        }
    }

    public JsonObject transfer(JsonObject params) {
        JsonObject p = params == null ? new JsonObject() : params;
        SlotSelector from = parseSelector(p, "from");
        SlotSelector to = parseSelector(p, "to");
        String item = JsonParams.optionalString(p, "item", "item");
        int count = parseCount(p);
        boolean dryRun = JsonParams.optionalBoolean(p, "dryRun", "dryRun", false);
        try {
            return transfers.transfer(from, to, item, count, dryRun)
                .toJson();
        } catch (BeaException ex) {
            throw toRpc(ex);
        }
    }

    private static SlotSelector parseSelector(JsonObject params, String key) {
        JsonObject obj = JsonParams.requireObject(params, key, key);
        String handle = JsonParams.requireNonEmptyString(obj, "handle", key + ".handle");
        Integer slot = JsonParams.optionalInt(obj, "slot", key + ".slot");
        if (slot != null && slot.intValue() < 0) {
            throw JsonParams.invalid("parameter '" + key + ".slot' must be >= 0");
        }
        String role = JsonParams.optionalString(obj, "role", key + ".role");
        if (role != null && role.isEmpty()) {
            throw JsonParams.invalid("parameter '" + key + ".role' must not be empty");
        }
        return new SlotSelector(handle, slot, role);
    }

    private static int parseCount(JsonObject params) {
        if (!JsonParams.has(params, "count")) return Integer.MAX_VALUE;
        JsonElement e = params.get("count");
        if (e.isJsonPrimitive() && e.getAsJsonPrimitive()
            .isString()) {
            if ("max".equals(e.getAsString())) return Integer.MAX_VALUE;
            throw JsonParams.invalid("parameter 'count' must be a positive integer or \"max\"");
        }
        if (e.isJsonPrimitive() && e.getAsJsonPrimitive()
            .isNumber()) {
            int value = JsonParams.asInt(e, "count");
            if (value <= 0) throw JsonParams.invalid("parameter 'count' must be a positive integer or \"max\"");
            return value;
        }
        throw JsonParams.invalid("parameter 'count' must be a positive integer or \"max\"");
    }

    private static RpcException toRpc(BeaException ex) {
        return new RpcException(ex.code, ex.getMessage());
    }
}
