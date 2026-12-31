package com.koracan.tea.ae;

import java.util.List;

import com.google.gson.JsonElement;
import com.koracan.tea.model.ErrorCodes;
import com.koracan.tea.model.ItemLookup;
import com.koracan.tea.model.ItemQueryText;
import com.koracan.tea.model.Pos;
import com.koracan.tea.rpc.ApiModule;
import com.koracan.tea.rpc.ApiRegistry;
import com.koracan.tea.rpc.Params;
import com.koracan.tea.rpc.RpcContext;
import com.koracan.tea.rpc.RpcMethod;

public final class AeApi implements ApiModule {

    private final AeNetworkService networks;
    private final AeStorageService storage;
    private final ItemLookup lookup;
    private final ResourceParser resources;

    public AeApi(ItemLookup lookup) {
        this(new AeNetworkIndex(), lookup);
    }

    public AeApi(AeNetworkIndex index, ItemLookup lookup) {
        this(
            new AeNetworkService(new Ae2NetworkReadAccess(index)),
            new AeStorageService(new Ae2StorageReadAccess(index), lookup),
            lookup);
    }

    public AeApi(AeNetworkReadAccess networkAccess, AeStorageReadAccess storageAccess, ItemLookup lookup) {
        this(new AeNetworkService(networkAccess), new AeStorageService(storageAccess, lookup), lookup);
    }

    public AeApi(AeNetworkService networks, AeStorageService storage) {
        this(networks, storage, ItemLookup.empty());
    }

    public AeApi(AeNetworkService networks, AeStorageService storage, ItemLookup lookup) {
        if (networks == null) throw new IllegalArgumentException("networks must not be null");
        if (storage == null) throw new IllegalArgumentException("storage must not be null");
        this.networks = networks;
        this.storage = storage;
        this.lookup = lookup == null ? ItemLookup.empty() : lookup;
        this.resources = new ResourceParser(this.lookup);
    }

    @Override
    public void register(ApiRegistry registry) {
        registry.register("ae.list", new RpcMethod<Void, List<AeNetworkSummary>>() {

            @Override
            public Void parse(Params params) {
                return null;
            }

            @Override
            public List<AeNetworkSummary> invoke(Void request, RpcContext ctx) {
                return networks.listNetworks();
            }

            @Override
            public JsonElement encode(List<AeNetworkSummary> result) {
                return AeViews.networks(result);
            }
        });
        registry.register("ae.network.get", new RpcMethod<AeNetworkGetRequest, AeNetworkPage>() {

            @Override
            public AeNetworkGetRequest parse(Params params) {
                String handle = params.requireNonEmptyString("handle");
                AeTopologyScope scope = AeTopologyParams.parseScope(params.optionalObject("scope"));
                AeTopologyFilter filter = AeTopologyParams.parseFilter(params.optionalObject("filter"));
                int limit = AeTopologyParams.parseLimit(params.optionalInt("limit"));
                String cursor = params.optionalString("cursor");
                int offset = cursor == null ? 0 : AeTopologyParams.parseCursor(cursor);
                return new AeNetworkGetRequest(handle, scope, filter, offset, limit);
            }

            @Override
            public AeNetworkPage invoke(AeNetworkGetRequest request, RpcContext ctx) {
                return networks.networkGet(request);
            }

            @Override
            public JsonElement encode(AeNetworkPage result) {
                return AeViews.networkGet(result);
            }
        });
        registry.register("ae.network.resolve", new RpcMethod<AeNetworkResolveRequest, AeResolveResult>() {

            @Override
            public AeNetworkResolveRequest parse(Params params) {
                Pos pos = AeRequestParams.parsePos(params.requireObject("pos"));
                return new AeNetworkResolveRequest(pos, parseSide(params));
            }

            @Override
            public AeResolveResult invoke(AeNetworkResolveRequest request, RpcContext ctx) {
                return networks.networkResolve(request);
            }

            @Override
            public JsonElement encode(AeResolveResult result) {
                return AeViews.networkResolve(result);
            }
        });
        registry.register("ae.storage.list", new RpcMethod<StorageListRequest, StorageListResponse>() {

            @Override
            public StorageListRequest parse(Params params) {
                String handle = params.requireNonEmptyString("handle");
                String channel = params.optionalChoice("channel", "all", "item", "fluid", "all");
                String rawQuery = params.optionalString("query");
                ItemQueryText query = rawQuery == null ? null : ItemQueryText.of(rawQuery);
                String sort = params.optionalChoice("sort", "name", "name", "count", "countDesc");
                int limit = AeRequestParams.parseLimit(
                    params.optionalInt("limit"),
                    AeStorageService.DEFAULT_LIMIT,
                    AeStorageService.MAX_LIMIT,
                    "limit");
                String cursor = params.optionalString("cursor");
                int offset = cursor == null ? 0 : AeRequestParams.parseCursor(cursor, "cursor");
                boolean includeNbt = params.optionalBoolean("nbt", false);
                return new StorageListRequest(handle, channel, query, sort, offset, limit, includeNbt);
            }

            @Override
            public StorageListResponse invoke(StorageListRequest request, RpcContext ctx) {
                return storage.list(request);
            }

            @Override
            public JsonElement encode(StorageListResponse result) {
                return AeViews.storageList(result, lookup);
            }
        });
        registry.register("ae.storage.get", new RpcMethod<StorageGetRequest, StorageGetResponse>() {

            @Override
            public StorageGetRequest parse(Params params) {
                String handle = params.requireNonEmptyString("handle");
                ResourceRef resource = resources.parseKey(params.requireObject("resource"), "resource");
                return new StorageGetRequest(handle, resource);
            }

            @Override
            public StorageGetResponse invoke(StorageGetRequest request, RpcContext ctx) {
                return storage.get(request);
            }

            @Override
            public JsonElement encode(StorageGetResponse result) {
                return AeViews.storageGet(result);
            }
        });
    }

    private static Integer parseSide(Params params) {
        if (!params.has("side")) return null;
        JsonElement element = params.requireElement("side");
        if (element != null && element.isJsonPrimitive()
            && element.getAsJsonPrimitive()
                .isString()) {
            Integer side = AeTopologyNode.sideOrdinal(element.getAsString());
            if (side == null) {
                throw ErrorCodes.invalidParams("parameter 'side' must be one of down|up|north|south|east|west");
            }
            return side;
        }
        if (element != null && element.isJsonPrimitive()
            && element.getAsJsonPrimitive()
                .isNumber()) {
            int value = params.optionalInt("side")
                .intValue();
            if (value < -1 || value > 6) {
                throw ErrorCodes.invalidParams("parameter 'side' must be one of down|up|north|south|east|west");
            }
            return Integer.valueOf(value);
        }
        throw ErrorCodes.invalidParams("parameter 'side' must be one of down|up|north|south|east|west");
    }
}
