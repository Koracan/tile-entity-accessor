package com.koracan.tea.core;

import java.util.Objects;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.koracan.tea.model.ItemLookup;
import com.koracan.tea.model.TeaException;
import com.koracan.tea.model.WorldGateway;
import com.koracan.tea.rpc.ApiModule;
import com.koracan.tea.rpc.ApiRegistry;
import com.koracan.tea.rpc.RawRpcMethod;
import com.koracan.tea.rpc.RpcContext;
import com.koracan.tea.rpc.RpcException;

/** JSON-RPC module exposing {@code search}, {@code inspect} and {@code transfer}. */
public final class ContainerApi implements ApiModule {

    private final ContainerService containers;
    private final TransferService transfers;
    private final ItemLookup lookup;

    public ContainerApi(WorldGateway gateway, ItemLookup lookup) {
        Objects.requireNonNull(gateway, "gateway");
        this.lookup = lookup == null ? ItemLookup.empty() : lookup;
        this.containers = new ContainerService(gateway, lookup);
        this.transfers = new TransferService(gateway, lookup);
    }

    @Override
    public void register(ApiRegistry registry) {
        registry.register("search", new RawRpcMethod() {

            @Override
            public Object invoke(JsonObject params, RpcContext ctx) {
                return search(params);
            }
        });
        registry.register("inspect", new RawRpcMethod() {

            @Override
            public Object invoke(JsonObject params, RpcContext ctx) {
                return inspect(params);
            }
        });
        registry.register("transfer", new RawRpcMethod() {

            @Override
            public Object invoke(JsonObject params, RpcContext ctx) {
                return transfer(params);
            }
        });
    }

    public JsonObject search(JsonObject params) {
        try {
            return containers.search(params);
        } catch (TeaException ex) {
            throw toRpc(ex);
        }
    }

    public JsonObject inspect(JsonObject params) {
        JsonObject p = params == null ? new JsonObject() : params;
        String handle = JsonParams.requireNonEmptyString(p, "handle", "handle");
        boolean nbt = JsonParams.optionalBoolean(p, "nbt", "nbt", false);
        try {
            return containers.inspect(handle, nbt);
        } catch (TeaException ex) {
            throw toRpc(ex);
        }
    }

    public JsonObject transfer(JsonObject params) {
        JsonObject p = params == null ? new JsonObject() : params;
        boolean hasFluid = JsonParams.has(p, "fluid");
        boolean hasItem = JsonParams.has(p, "item");
        if (hasFluid && hasItem) {
            throw JsonParams.invalid("parameters 'item' and 'fluid' are mutually exclusive");
        }
        int count = parseCount(p);
        boolean dryRun = JsonParams.optionalBoolean(p, "dryRun", "dryRun", false);
        if (hasFluid) {
            FluidSelector from = parseFluidSelector(p, "from");
            FluidSelector to = parseFluidSelector(p, "to");
            String fluid = JsonParams.optionalString(p, "fluid", "fluid");
            try {
                return transfers.transferFluid(from, to, fluid, count, dryRun)
                    .toJson();
            } catch (TeaException ex) {
                throw toRpc(ex);
            }
        }
        SlotSelector from = parseSlotSelector(p, "from");
        SlotSelector to = parseSlotSelector(p, "to");
        String item = JsonParams.optionalString(p, "item", "item");
        try {
            return transfers.transfer(from, to, item, count, dryRun)
                .toJson(lookup);
        } catch (TeaException ex) {
            throw toRpc(ex);
        }
    }

    private static SlotSelector parseSlotSelector(JsonObject params, String key) {
        JsonObject obj = JsonParams.requireObject(params, key, key);
        String handle = JsonParams.requireNonEmptyString(obj, "handle", key + ".handle");
        if (JsonParams.has(obj, "port")) {
            if (JsonParams.has(obj, "slot")) {
                throw JsonParams.invalid("parameters '" + key + ".slot' and '" + key + ".port' are mutually exclusive");
            }
            throw JsonParams.invalid("parameter '" + key + ".port' is only supported for fluid transfers");
        }
        Integer slot = JsonParams.optionalInt(obj, "slot", key + ".slot");
        if (slot != null && slot.intValue() < 0) {
            throw JsonParams.invalid("parameter '" + key + ".slot' must be >= 0");
        }
        String role = JsonParams.optionalString(obj, "role", key + ".role");
        if (role != null && role.isEmpty()) {
            throw JsonParams.invalid("parameter '" + key + ".role' must not be empty");
        }
        String owner = JsonParams.optionalString(obj, "owner", key + ".owner");
        if (owner != null && owner.isEmpty()) {
            throw JsonParams.invalid("parameter '" + key + ".owner' must not be empty");
        }
        return new SlotSelector(handle, slot, role, owner);
    }

    private static FluidSelector parseFluidSelector(JsonObject params, String key) {
        JsonObject obj = JsonParams.requireObject(params, key, key);
        String handle = JsonParams.requireNonEmptyString(obj, "handle", key + ".handle");
        boolean hasSlot = JsonParams.has(obj, "slot");
        boolean hasPort = JsonParams.has(obj, "port");
        if (hasSlot && hasPort) {
            throw JsonParams.invalid("parameters '" + key + ".slot' and '" + key + ".port' are mutually exclusive");
        }
        if (hasSlot) {
            throw JsonParams.invalid("parameter '" + key + ".slot' is not supported for fluid transfers");
        }
        if (JsonParams.has(obj, "owner")) {
            throw JsonParams.invalid("parameter '" + key + ".owner' is only supported for item transfers");
        }
        Integer port = JsonParams.optionalInt(obj, "port", key + ".port");
        if (port != null && port.intValue() < 0) {
            throw JsonParams.invalid("parameter '" + key + ".port' must be >= 0");
        }
        String role = JsonParams.optionalString(obj, "role", key + ".role");
        if (role != null && role.isEmpty()) {
            throw JsonParams.invalid("parameter '" + key + ".role' must not be empty");
        }
        return new FluidSelector(handle, port, role);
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

    private static RpcException toRpc(TeaException ex) {
        return new RpcException(ex.code, ex.getMessage());
    }
}
