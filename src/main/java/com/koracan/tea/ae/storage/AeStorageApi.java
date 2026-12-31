package com.koracan.tea.ae.storage;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.koracan.tea.ae.AeNetworkIndex;
import com.koracan.tea.ae.ResourceParser;
import com.koracan.tea.ae.ResourceRef;
import com.koracan.tea.model.ErrorCodes;
import com.koracan.tea.model.ItemLookup;
import com.koracan.tea.model.WorldGateway;
import com.koracan.tea.rpc.ApiModule;
import com.koracan.tea.rpc.ApiRegistry;
import com.koracan.tea.rpc.Params;
import com.koracan.tea.rpc.RpcContext;
import com.koracan.tea.rpc.RpcMethod;

public final class AeStorageApi implements ApiModule {

    private final AeStorageMoveService moves;
    private final ResourceParser resources;

    public AeStorageApi(WorldGateway gateway, ItemLookup lookup) {
        this(new AeNetworkIndex(), gateway, lookup);
    }

    public AeStorageApi(AeNetworkIndex index, WorldGateway gateway, ItemLookup lookup) {
        this(new Ae2StorageAccess(index), gateway, lookup);
    }

    public AeStorageApi(AeStorageAccess access, WorldGateway gateway, ItemLookup lookup) {
        this(new AeStorageMoveService(access, gateway), lookup);
    }

    public AeStorageApi(AeStorageMoveService moves) {
        this(moves, ItemLookup.empty());
    }

    public AeStorageApi(AeStorageMoveService moves, ItemLookup lookup) {
        if (moves == null) throw new IllegalArgumentException("moves must not be null");
        this.moves = moves;
        this.resources = new ResourceParser(lookup);
    }

    @Override
    public void register(ApiRegistry registry) {
        registry.register("ae.storage.extract", new RpcMethod<StorageExtractRequest, StorageMoveResult>() {

            @Override
            public StorageExtractRequest parse(Params params) {
                String handle = params.requireNonEmptyString("handle");
                ResourceRef resource = resources.parseKey(params.requireObject("resource"), "resource");
                long count = params.optionalNumberOrMax("count", Long.MAX_VALUE, Long.MAX_VALUE);
                StorageSelect to = parseSelect(params, "to");
                boolean dryRun = params.optionalBoolean("dryRun", false);
                return new StorageExtractRequest(handle, resource, count, to, dryRun);
            }

            @Override
            public StorageMoveResult invoke(StorageExtractRequest request, RpcContext ctx) {
                return moves.extract(request);
            }

            @Override
            public JsonElement encode(StorageMoveResult result) {
                return moveJson(result);
            }
        });
        registry.register("ae.storage.inject", new RpcMethod<StorageInjectRequest, StorageMoveResult>() {

            @Override
            public StorageInjectRequest parse(Params params) {
                String handle = params.requireNonEmptyString("handle");
                StorageSelect from = parseSelect(params, "from");
                ResourceRef resource = null;
                if (params.has("resource")) {
                    resource = resources.parseKey(params.requireObject("resource"), "resource");
                }
                long count = params.optionalNumberOrMax("count", Long.MAX_VALUE, Long.MAX_VALUE);
                boolean dryRun = params.optionalBoolean("dryRun", false);
                return new StorageInjectRequest(handle, from, resource, count, dryRun);
            }

            @Override
            public StorageMoveResult invoke(StorageInjectRequest request, RpcContext ctx) {
                return moves.inject(request);
            }

            @Override
            public JsonElement encode(StorageMoveResult result) {
                return moveJson(result);
            }
        });
    }

    private static StorageSelect parseSelect(Params params, String key) {
        Params obj = params.requireObject(key);
        String handle = obj.requireNonEmptyString("handle");
        boolean hasSlot = obj.has("slot");
        boolean hasPort = obj.has("port");
        if (hasSlot && hasPort) {
            throw ErrorCodes
                .invalidParams("parameters '" + key + ".slot' and '" + key + ".port' are mutually exclusive");
        }
        Integer slot = obj.optionalInt("slot");
        if (slot != null && slot.intValue() < 0) {
            throw ErrorCodes.invalidParams("parameter '" + key + ".slot' must be >= 0");
        }
        Integer port = obj.optionalInt("port");
        if (port != null && port.intValue() < 0) {
            throw ErrorCodes.invalidParams("parameter '" + key + ".port' must be >= 0");
        }
        String role = obj.optionalString("role");
        if (role != null && role.isEmpty()) {
            throw ErrorCodes.invalidParams("parameter '" + key + ".role' must not be empty");
        }
        String owner = obj.optionalString("owner");
        if (owner != null && owner.isEmpty()) {
            throw ErrorCodes.invalidParams("parameter '" + key + ".owner' must not be empty");
        }
        return new StorageSelect(handle, slot, port, role, owner);
    }

    private static JsonObject moveJson(StorageMoveResult result) {
        JsonObject out = new JsonObject();
        out.addProperty("moved", Math.max(0L, result.moved));
        out.addProperty("dryRun", result.dryRun);
        return out;
    }
}
