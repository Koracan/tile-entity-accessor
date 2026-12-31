package com.koracan.tea.ae.config;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.koracan.tea.ae.AeNetworkIndex;
import com.koracan.tea.ae.AeRequestParams;
import com.koracan.tea.ae.DimBox;
import com.koracan.tea.ae.ResourceParser;
import com.koracan.tea.ae.ResourceStack;
import com.koracan.tea.model.ErrorCodes;
import com.koracan.tea.model.ItemLookup;
import com.koracan.tea.rpc.ApiModule;
import com.koracan.tea.rpc.ApiRegistry;
import com.koracan.tea.rpc.Params;
import com.koracan.tea.rpc.RpcContext;
import com.koracan.tea.rpc.RpcMethod;

public final class AePartConfigApi implements ApiModule {

    private static final Set<String> UPDATE_FIELDS = new HashSet<String>(
        Arrays.asList("node", "settings", "priority", "filterSlots", "oreFilter", "levelEmitter"));

    private final AePartConfigService service;
    private final ItemLookup lookup;
    private final ResourceParser resources;

    public AePartConfigApi(AeNetworkIndex index, ItemLookup lookup) {
        this(new AePartConfigService(new Ae2PartConfigAccess(index, lookup)), lookup);
    }

    public AePartConfigApi(AePartConfigAccess access) {
        this(new AePartConfigService(access), ItemLookup.empty());
    }

    public AePartConfigApi(AePartConfigAccess access, ItemLookup lookup) {
        this(new AePartConfigService(access), lookup);
    }

    public AePartConfigApi(AePartConfigService service) {
        this(service, ItemLookup.empty());
    }

    public AePartConfigApi(AePartConfigService service, ItemLookup lookup) {
        if (service == null) throw new IllegalArgumentException("service must not be null");
        this.service = service;
        this.lookup = lookup == null ? ItemLookup.empty() : lookup;
        this.resources = new ResourceParser(this.lookup);
    }

    @Override
    public void register(ApiRegistry registry) {
        registry.register("ae.part.list", new RpcMethod<PartListRequest, PartListResponse>() {

            @Override
            public PartListRequest parse(Params params) {
                String handle = params.requireNonEmptyString("handle");
                Params boxParams = params.optionalObject("box");
                DimBox box = boxParams == null ? null : AeRequestParams.parseBox(boxParams, "box");
                int limit = AeRequestParams.parseLimit(
                    params.optionalInt("limit"),
                    AePartConfigService.DEFAULT_LIMIT,
                    AePartConfigService.MAX_LIMIT,
                    "limit");
                String cursor = params.optionalString("cursor");
                int offset = cursor == null ? 0 : AeRequestParams.parseCursor(cursor, "cursor");
                return new PartListRequest(handle, box, offset, limit);
            }

            @Override
            public PartListResponse invoke(PartListRequest request, RpcContext ctx) {
                return service.list(request);
            }

            @Override
            public JsonElement encode(PartListResponse result) {
                return AePartConfigViews.partList(result, lookup);
            }
        });
        registry.register("ae.part.get", new RpcMethod<PartGetRequest, AePartSnapshot>() {

            @Override
            public PartGetRequest parse(Params params) {
                return new PartGetRequest(params.requireNonEmptyString("node"));
            }

            @Override
            public AePartSnapshot invoke(PartGetRequest request, RpcContext ctx) {
                return service.get(request);
            }

            @Override
            public JsonElement encode(AePartSnapshot result) {
                return AePartConfigViews.snapshot(result, lookup);
            }
        });
        registry.register("ae.part.update", new RpcMethod<AePartUpdateRequest, AePartSnapshot>() {

            @Override
            public AePartUpdateRequest parse(Params params) {
                String node = params.requireNonEmptyString("node");
                for (Map.Entry<String, JsonElement> entry : params.raw()
                    .entrySet()) {
                    if (!UPDATE_FIELDS.contains(entry.getKey())) {
                        throw ErrorCodes.invalidParams("unknown parameter '" + entry.getKey() + "'");
                    }
                }
                Map<String, String> settings = parseSettings(params);
                Integer priority = params.has("priority") ? Integer.valueOf(params.requireInt("priority")) : null;
                boolean hasFilterSlots = params.has("filterSlots");
                List<ResourceStack> filterSlots = hasFilterSlots ? parseFilterSlots(params) : null;
                boolean hasOreFilter = params.has("oreFilter");
                String oreFilter = hasOreFilter ? params.requireString("oreFilter") : null;
                AeLevelEmitterUpdate levelEmitter = params.has("levelEmitter")
                    ? parseLevelEmitter(params.requireObject("levelEmitter"))
                    : null;
                return new AePartUpdateRequest(
                    node,
                    settings,
                    priority,
                    hasFilterSlots,
                    filterSlots,
                    hasOreFilter,
                    oreFilter,
                    levelEmitter);
            }

            @Override
            public AePartSnapshot invoke(AePartUpdateRequest request, RpcContext ctx) {
                return service.update(request);
            }

            @Override
            public JsonElement encode(AePartSnapshot result) {
                return AePartConfigViews.snapshot(result, lookup);
            }
        });
    }

    private static Map<String, String> parseSettings(Params params) {
        if (!params.has("settings")) return null;
        Params settingsParams = params.requireObject("settings");
        Map<String, String> out = new LinkedHashMap<String, String>();
        for (Map.Entry<String, JsonElement> entry : settingsParams.raw()
            .entrySet()) {
            String name = entry.getKey();
            JsonElement value = entry.getValue();
            if (value == null || value.isJsonNull()
                || !value.isJsonPrimitive()
                || !value.getAsJsonPrimitive()
                    .isString()) {
                throw ErrorCodes.invalidParams("parameter 'settings." + name + "' must be a string");
            }
            out.put(name, value.getAsString());
        }
        return out;
    }

    private List<ResourceStack> parseFilterSlots(Params params) {
        JsonArray array = params.requireArray("filterSlots");
        List<ResourceStack> out = new ArrayList<ResourceStack>(array.size());
        for (int i = 0; i < array.size(); i++) {
            JsonElement slotElement = array.get(i);
            String path = "filterSlots[" + i + "]";
            if (slotElement == null || slotElement.isJsonNull()) {
                out.add(null);
                continue;
            }
            if (!slotElement.isJsonObject()) {
                throw ErrorCodes.invalidParams("parameter '" + path + "' must be a resource object or null");
            }
            Params element = AeRequestParams.nested(slotElement.getAsJsonObject(), path);
            out.add(resources.parseSpec(element, path, 1L, false));
        }
        return out;
    }

    private static AeLevelEmitterUpdate parseLevelEmitter(Params le) {
        boolean hasThreshold = false;
        Long threshold = null;
        boolean hasSlots = false;
        List<AeLevelEmitterUpdate.SlotUpdate> slots = new ArrayList<AeLevelEmitterUpdate.SlotUpdate>();
        for (Map.Entry<String, JsonElement> entry : le.raw()
            .entrySet()) {
            String key = entry.getKey();
            if ("threshold".equals(key)) {
                hasThreshold = true;
                if (le.has("threshold")) threshold = Long.valueOf(le.requireLong("threshold"));
            } else if ("slots".equals(key)) {
                hasSlots = true;
                if (le.has("slots")) {
                    JsonArray array = le.requireArray("slots");
                    for (int i = 0; i < array.size(); i++) {
                        String path = "levelEmitter.slots[" + i + "]";
                        JsonElement slotElement = array.get(i);
                        if (slotElement == null || !slotElement.isJsonObject()) {
                            throw ErrorCodes.invalidParams("parameter '" + path + "' must be an object");
                        }
                        for (Map.Entry<String, JsonElement> slotEntry : slotElement.getAsJsonObject()
                            .entrySet()) {
                            String slotKey = slotEntry.getKey();
                            if (!"index".equals(slotKey) && !"threshold".equals(slotKey)
                                && !"active".equals(slotKey)
                                && !"inverted".equals(slotKey)) {
                                throw ErrorCodes.invalidParams("unknown parameter '" + path + "." + slotKey + "'");
                            }
                        }
                        Params slotParams = AeRequestParams.nested(slotElement.getAsJsonObject(), path);
                        if (!slotParams.has("index")) {
                            throw ErrorCodes.invalidParams("missing required parameter '" + path + ".index'");
                        }
                        int index = slotParams.requireInt("index");
                        Long slotThreshold = slotParams.has("threshold") ? slotParams.optionalLong("threshold") : null;
                        Boolean active = slotParams.has("active")
                            ? Boolean.valueOf(slotParams.optionalBoolean("active", false))
                            : null;
                        Boolean inverted = slotParams.has("inverted")
                            ? Boolean.valueOf(slotParams.optionalBoolean("inverted", false))
                            : null;
                        slots.add(new AeLevelEmitterUpdate.SlotUpdate(index, slotThreshold, active, inverted));
                    }
                }
            } else {
                throw ErrorCodes.invalidParams("unknown parameter 'levelEmitter." + key + "'");
            }
        }
        return new AeLevelEmitterUpdate(hasThreshold, threshold, hasSlots, slots);
    }
}
