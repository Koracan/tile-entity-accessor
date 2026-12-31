package com.koracan.tea.ae.patterns;

import com.google.gson.JsonElement;
import com.koracan.tea.ae.AeNetworkIndex;
import com.koracan.tea.ae.AeRequestParams;
import com.koracan.tea.ae.DimBox;
import com.koracan.tea.ae.ResourceParser;
import com.koracan.tea.core.SlotSelector;
import com.koracan.tea.model.ErrorCodes;
import com.koracan.tea.model.ItemLookup;
import com.koracan.tea.model.ItemQueryText;
import com.koracan.tea.model.WorldGateway;
import com.koracan.tea.rpc.ApiModule;
import com.koracan.tea.rpc.ApiRegistry;
import com.koracan.tea.rpc.Params;
import com.koracan.tea.rpc.RpcContext;
import com.koracan.tea.rpc.RpcMethod;

public final class AePatternsApi implements ApiModule {

    private final AePatternsService service;
    private final ItemLookup lookup;
    private final ResourceParser resources;

    public AePatternsApi(AeNetworkIndex index, WorldGateway gateway, ItemLookup lookup) {
        this(new Ae2PatternAccess(index, gateway, lookup), lookup);
    }

    public AePatternsApi(AePatternAccess access, ItemLookup lookup) {
        this(new AePatternsService(access, lookup), lookup);
    }

    public AePatternsApi(AePatternsService service) {
        this(service, ItemLookup.empty());
    }

    public AePatternsApi(AePatternsService service, ItemLookup lookup) {
        if (service == null) throw new IllegalArgumentException("service must not be null");
        this.service = service;
        this.lookup = lookup == null ? ItemLookup.empty() : lookup;
        this.resources = new ResourceParser(this.lookup);
    }

    @Override
    public void register(ApiRegistry registry) {
        registry.register("ae.providers.list", new RpcMethod<ProviderListRequest, ProviderListResponse>() {

            @Override
            public ProviderListRequest parse(Params params) {
                String handle = params.requireNonEmptyString("handle");
                DimBox box = parseBox(params);
                int limit = AeRequestParams.parseLimit(
                    params.optionalInt("limit"),
                    AePatternsService.DEFAULT_LIMIT,
                    AePatternsService.MAX_LIMIT,
                    "limit");
                String cursor = params.optionalString("cursor");
                int offset = cursor == null ? 0 : AeRequestParams.parseCursor(cursor, "cursor");
                return new ProviderListRequest(handle, box, offset, limit);
            }

            @Override
            public ProviderListResponse invoke(ProviderListRequest request, RpcContext ctx) {
                return service.providersList(request);
            }

            @Override
            public JsonElement encode(ProviderListResponse result) {
                return PatternViews.providerList(result);
            }
        });
        registry.register("ae.patterns.list", new RpcMethod<PatternListRequest, PatternListResponse>() {

            @Override
            public PatternListRequest parse(Params params) {
                String handle = params.requireNonEmptyString("handle");
                String provider = params.optionalNonEmptyString("provider");
                DimBox box = parseBox(params);
                String rawQuery = params.optionalString("query");
                ItemQueryText query = rawQuery == null ? null : ItemQueryText.of(rawQuery);
                int limit = AeRequestParams.parseLimit(
                    params.optionalInt("limit"),
                    AePatternsService.DEFAULT_LIMIT,
                    AePatternsService.MAX_LIMIT,
                    "limit");
                String cursor = params.optionalString("cursor");
                int offset = cursor == null ? 0 : AeRequestParams.parseCursor(cursor, "cursor");
                return new PatternListRequest(handle, provider, box, query, offset, limit);
            }

            @Override
            public PatternListResponse invoke(PatternListRequest request, RpcContext ctx) {
                return service.patternsList(request);
            }

            @Override
            public JsonElement encode(PatternListResponse result) {
                return PatternViews.patternList(result, lookup);
            }
        });
        registry.register("ae.patterns.add", new RpcMethod<PatternAddRequest, PatternAddResponse>() {

            @Override
            public PatternAddRequest parse(Params params) {
                String provider = params.requireNonEmptyString("provider");
                Integer slot = params.optionalInt("slot");
                if (slot != null && slot.intValue() < 0) {
                    throw ErrorCodes.invalidParams("parameter 'slot' must be >= 0");
                }
                boolean replace = params.optionalBoolean("replace", false);
                PatternSpecData spec = PatternSpecParser.parse(params.requireObject("spec"), resources);
                return new PatternAddRequest(provider, slot, replace, spec);
            }

            @Override
            public PatternAddResponse invoke(PatternAddRequest request, RpcContext ctx) {
                return service.patternsAdd(request);
            }

            @Override
            public JsonElement encode(PatternAddResponse result) {
                return PatternViews.patternAdd(result, lookup);
            }
        });
        registry.register("ae.patterns.remove", new RpcMethod<PatternRemoveRequest, PatternRemoveResponse>() {

            @Override
            public PatternRemoveRequest parse(Params params) {
                String provider = params.requireNonEmptyString("provider");
                int slot = params.requireInt("slot");
                if (slot < 0) throw ErrorCodes.invalidParams("parameter 'slot' must be >= 0");
                SlotSelector target = parseItemSelector(params.optionalObject("to"), "to");
                return new PatternRemoveRequest(provider, slot, target);
            }

            @Override
            public PatternRemoveResponse invoke(PatternRemoveRequest request, RpcContext ctx) {
                return service.patternsRemove(request);
            }

            @Override
            public JsonElement encode(PatternRemoveResponse result) {
                return PatternViews.patternRemove(result, lookup);
            }
        });
    }

    private static DimBox parseBox(Params params) {
        Params box = params.optionalObject("box");
        if (box == null) return null;
        return AeRequestParams.parseBox(box, "box");
    }

    private static SlotSelector parseItemSelector(Params obj, String path) {
        if (obj == null) return null;
        String handle = obj.requireNonEmptyString("handle");
        boolean hasSlot = obj.has("slot");
        boolean hasPort = obj.has("port");
        if (hasSlot && hasPort) {
            throw ErrorCodes
                .invalidParams("parameters '" + path + ".slot' and '" + path + ".port' are mutually exclusive");
        }
        if (hasPort) {
            throw ErrorCodes.invalidParams("parameter '" + path + ".port' is not supported for pattern delivery");
        }
        Integer slot = obj.optionalInt("slot");
        if (slot != null && slot.intValue() < 0) {
            throw ErrorCodes.invalidParams("parameter '" + path + ".slot' must be >= 0");
        }
        String role = obj.optionalString("role");
        if (role != null && role.isEmpty()) {
            throw ErrorCodes.invalidParams("parameter '" + path + ".role' must not be empty");
        }
        String owner = obj.optionalString("owner");
        if (owner != null && owner.isEmpty()) {
            throw ErrorCodes.invalidParams("parameter '" + path + ".owner' must not be empty");
        }
        return new SlotSelector(handle, slot, role, owner);
    }
}
