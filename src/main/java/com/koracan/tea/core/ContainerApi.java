package com.koracan.tea.core;

import java.util.Objects;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.koracan.tea.model.ErrorCodes;
import com.koracan.tea.model.ItemLookup;
import com.koracan.tea.model.ItemQueryText;
import com.koracan.tea.model.TeaException;
import com.koracan.tea.model.WorldGateway;
import com.koracan.tea.rpc.ApiModule;
import com.koracan.tea.rpc.ApiRegistry;
import com.koracan.tea.rpc.Params;
import com.koracan.tea.rpc.RpcContext;
import com.koracan.tea.rpc.RpcException;
import com.koracan.tea.rpc.RpcMethod;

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
        registry.register("search", new RpcMethod<SearchRequest, SearchResult>() {

            @Override
            public SearchRequest parse(Params params) {
                return parseSearch(params);
            }

            @Override
            public SearchResult invoke(SearchRequest request, RpcContext ctx) {
                return invokeSearch(request);
            }

            @Override
            public JsonElement encode(SearchResult result) {
                return CoreViews.searchJson(result, lookup);
            }
        });
        registry.register("inspect", new RpcMethod<InspectRequest, InspectView>() {

            @Override
            public InspectRequest parse(Params params) {
                return parseInspect(params);
            }

            @Override
            public InspectView invoke(InspectRequest request, RpcContext ctx) {
                return invokeInspect(request);
            }

            @Override
            public JsonElement encode(InspectView result) {
                return CoreViews.inspectJson(result, result.includeNbt, lookup);
            }
        });
        registry.register("transfer", new RpcMethod<TransferRequest, TransferOutcome>() {

            @Override
            public TransferRequest parse(Params params) {
                return parseTransfer(params);
            }

            @Override
            public TransferOutcome invoke(TransferRequest request, RpcContext ctx) {
                return invokeTransfer(request);
            }

            @Override
            public JsonElement encode(TransferOutcome result) {
                return CoreViews.transferJson(result, lookup);
            }
        });
    }

    public JsonObject search(JsonObject params) {
        return CoreViews.searchJson(invokeSearch(parseSearch(Params.of(params))), lookup);
    }

    public JsonObject inspect(JsonObject params) {
        InspectRequest request = parseInspect(Params.of(params));
        return CoreViews.inspectJson(invokeInspect(request), request.includeNbt, lookup);
    }

    public JsonObject transfer(JsonObject params) {
        return CoreViews.transferJson(invokeTransfer(parseTransfer(Params.of(params))), lookup);
    }

    private SearchRequest parseSearch(Params p) {
        String kind = p.optionalString("kind");
        if (kind != null && !isValidKind(kind)) {
            throw ErrorCodes
                .invalidParams("parameter 'kind' must be one of container, chest, machine, multiblock, fluid, any");
        }
        Integer dim = p.optionalInt("dim");
        int[] boxMin = null;
        int[] boxMax = null;
        Params box = p.optionalObject("box");
        if (box != null) {
            boxMin = box.requireIntArray("min", 3);
            boxMax = box.requireIntArray("max", 3);
            for (int i = 0; i < 3; i++) {
                if (boxMin[i] > boxMax[i]) {
                    throw ErrorCodes.invalidParams("parameter 'box.min' must be <= 'box.max' on every axis");
                }
            }
        }
        String rawItem = p.optionalString("item");
        ItemQueryText item = rawItem == null ? null : ItemQueryText.of(rawItem);
        String name = p.optionalString("name");
        boolean summary = p.optionalBoolean("summary", false);
        int limit = Paging.parseLimit(p, ContainerService.DEFAULT_LIMIT, ContainerService.MAX_LIMIT);
        int offset = Paging.parseOffset(p);
        return new SearchRequest(kind, dim, boxMin, boxMax, item, name, summary, limit, offset);
    }

    private InspectRequest parseInspect(Params p) {
        String handle = p.requireNonEmptyString("handle");
        boolean nbt = p.optionalBoolean("nbt", false);
        return new InspectRequest(handle, nbt);
    }

    private TransferRequest parseTransfer(Params p) {
        boolean hasFluid = p.has("fluid");
        boolean hasItem = p.has("item");
        if (hasFluid && hasItem) {
            throw ErrorCodes.invalidParams("parameters 'item' and 'fluid' are mutually exclusive");
        }
        int count = parseCount(p);
        boolean dryRun = p.optionalBoolean("dryRun", false);
        if (hasFluid) {
            FluidSelector from = parseFluidSelector(p, "from");
            FluidSelector to = parseFluidSelector(p, "to");
            String fluid = p.optionalString("fluid");
            return TransferRequest.fluid(from, to, fluid, count, dryRun);
        }
        SlotSelector from = parseSlotSelector(p, "from");
        SlotSelector to = parseSlotSelector(p, "to");
        String rawItem = p.optionalString("item");
        ItemQueryText item = rawItem == null ? null : ItemQueryText.of(rawItem);
        return TransferRequest.items(from, to, item, count, dryRun);
    }

    private static SlotSelector parseSlotSelector(Params params, String key) {
        Params obj = params.requireObject(key);
        String handle = obj.requireNonEmptyString("handle");
        if (obj.has("port")) {
            if (obj.has("slot")) {
                throw ErrorCodes
                    .invalidParams("parameters '" + key + ".slot' and '" + key + ".port' are mutually exclusive");
            }
            throw ErrorCodes.invalidParams("parameter '" + key + ".port' is only supported for fluid transfers");
        }
        Integer slot = obj.optionalInt("slot");
        if (slot != null && slot.intValue() < 0) {
            throw ErrorCodes.invalidParams("parameter '" + key + ".slot' must be >= 0");
        }
        String role = obj.optionalString("role");
        if (role != null && role.isEmpty()) {
            throw ErrorCodes.invalidParams("parameter '" + key + ".role' must not be empty");
        }
        String owner = obj.optionalString("owner");
        if (owner != null && owner.isEmpty()) {
            throw ErrorCodes.invalidParams("parameter '" + key + ".owner' must not be empty");
        }
        return new SlotSelector(handle, slot, role, owner);
    }

    private static FluidSelector parseFluidSelector(Params params, String key) {
        Params obj = params.requireObject(key);
        String handle = obj.requireNonEmptyString("handle");
        boolean hasSlot = obj.has("slot");
        boolean hasPort = obj.has("port");
        if (hasSlot && hasPort) {
            throw ErrorCodes
                .invalidParams("parameters '" + key + ".slot' and '" + key + ".port' are mutually exclusive");
        }
        if (hasSlot) {
            throw ErrorCodes.invalidParams("parameter '" + key + ".slot' is not supported for fluid transfers");
        }
        if (obj.has("owner")) {
            throw ErrorCodes.invalidParams("parameter '" + key + ".owner' is only supported for item transfers");
        }
        Integer port = obj.optionalInt("port");
        if (port != null && port.intValue() < 0) {
            throw ErrorCodes.invalidParams("parameter '" + key + ".port' must be >= 0");
        }
        String role = obj.optionalString("role");
        if (role != null && role.isEmpty()) {
            throw ErrorCodes.invalidParams("parameter '" + key + ".role' must not be empty");
        }
        return new FluidSelector(handle, port, role);
    }

    private static int parseCount(Params params) {
        if (!params.has("count")) return Integer.MAX_VALUE;
        long value = params.requireNumberOrMax("count", Integer.MAX_VALUE);
        if (value > Integer.MAX_VALUE) {
            throw ErrorCodes.invalidParams("parameter 'count' must be a positive integer or \"max\"");
        }
        return (int) value;
    }

    private static boolean isValidKind(String kind) {
        return "container".equals(kind) || "chest".equals(
            kind) || "machine".equals(kind) || "multiblock".equals(kind) || "fluid".equals(kind) || "any".equals(kind);
    }

    private SearchResult invokeSearch(SearchRequest request) {
        try {
            return containers.search(request);
        } catch (TeaException ex) {
            throw toRpc(ex);
        }
    }

    private InspectView invokeInspect(InspectRequest request) {
        try {
            return containers.inspect(request);
        } catch (TeaException ex) {
            throw toRpc(ex);
        }
    }

    private TransferOutcome invokeTransfer(TransferRequest request) {
        try {
            if (request.fluidMode) {
                return TransferOutcome.fluid(
                    transfers.transferFluid(
                        request.fromFluid,
                        request.toFluid,
                        request.fluid,
                        request.count,
                        request.dryRun));
            }
            return TransferOutcome.items(
                transfers.transfer(request.fromSlot, request.toSlot, request.item, request.count, request.dryRun));
        } catch (TeaException ex) {
            throw toRpc(ex);
        }
    }

    private static RpcException toRpc(TeaException ex) {
        return new RpcException(ex.code, ex.getMessage());
    }
}
