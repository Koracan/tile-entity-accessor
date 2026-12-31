package com.koracan.tea.craft;

import com.google.gson.JsonElement;
import com.koracan.tea.core.SlotSelector;
import com.koracan.tea.model.ErrorCodes;
import com.koracan.tea.model.ItemLookup;
import com.koracan.tea.model.TeaException;
import com.koracan.tea.rpc.ApiModule;
import com.koracan.tea.rpc.ApiRegistry;
import com.koracan.tea.rpc.Params;
import com.koracan.tea.rpc.RpcContext;
import com.koracan.tea.rpc.RpcException;
import com.koracan.tea.rpc.RpcMethod;

public final class ToolApi implements ApiModule {

    private final ToolRedemptionService service;
    private final ItemLookup lookup;

    public ToolApi(ToolRedemptionService service, ItemLookup lookup) {
        if (service == null) throw new IllegalArgumentException("service must not be null");
        this.service = service;
        this.lookup = lookup == null ? ItemLookup.empty() : lookup;
    }

    @Override
    public void register(ApiRegistry registry) {
        registry.register("tool.redeem", new RpcMethod<CraftRequests.ToolRedeem, ToolRedemptionService.Result>() {

            @Override
            public CraftRequests.ToolRedeem parse(Params params) {
                Params fromParams = params.requireObject("from");
                SlotSelector from = parseSelector(fromParams, "from");
                if (from.slot == null) {
                    throw ErrorCodes.invalidParams("parameter 'from.slot' is required for tool redemption");
                }
                Params toParams = params.optionalObject("to");
                SlotSelector to = toParams == null ? null : parseSelector(toParams, "to");
                boolean dryRun = params.optionalBoolean("dryRun", false);
                return new CraftRequests.ToolRedeem(from, to, dryRun);
            }

            @Override
            public ToolRedemptionService.Result invoke(CraftRequests.ToolRedeem request, RpcContext ctx) {
                try {
                    return service.redeem(request.from, request.to, request.dryRun);
                } catch (TeaException e) {
                    throw new RpcException(e.code, e.getMessage());
                }
            }

            @Override
            public JsonElement encode(ToolRedemptionService.Result result) {
                return CraftViews.toolRedemption(result, lookup);
            }
        });
    }

    private static SlotSelector parseSelector(Params selector, String key) {
        String handle = CraftParams.requiredNonBlank(selector, "handle");
        if (selector.has("port")) {
            throw ErrorCodes.invalidParams("parameter '" + key + ".port' is not supported for tool redemption");
        }
        Integer slot = CraftParams.optionalNonNegativeInt(selector, "slot");
        String role = selector.optionalString("role");
        if (role != null && role.isEmpty()) {
            throw ErrorCodes.invalidParams("parameter '" + key + ".role' must not be empty");
        }
        String owner = selector.optionalString("owner");
        if (owner != null && owner.isEmpty()) {
            throw ErrorCodes.invalidParams("parameter '" + key + ".owner' must not be empty");
        }
        return new SlotSelector(handle, slot, role, owner);
    }
}
