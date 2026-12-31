package com.koracan.tea.craft;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.koracan.tea.model.ErrorCodes;
import com.koracan.tea.model.ItemLookup;
import com.koracan.tea.model.ItemQueryText;
import com.koracan.tea.model.ItemStackData;
import com.koracan.tea.model.TeaException;
import com.koracan.tea.rpc.ApiModule;
import com.koracan.tea.rpc.ApiRegistry;
import com.koracan.tea.rpc.Params;
import com.koracan.tea.rpc.RpcContext;
import com.koracan.tea.rpc.RpcException;
import com.koracan.tea.rpc.RpcMethod;

public final class CraftApi implements ApiModule {

    private final CraftJobEngine engine;
    private final ItemLookup lookup;

    public CraftApi(CraftJobEngine engine, ItemLookup lookup) {
        if (engine == null) throw new IllegalArgumentException("engine must not be null");
        this.engine = engine;
        this.lookup = lookup == null ? ItemLookup.empty() : lookup;
    }

    @Override
    public void register(ApiRegistry registry) {
        registry.register("craft.plan", new RpcMethod<CraftRequests.Plan, CraftPlan>() {

            @Override
            public CraftRequests.Plan parse(Params params) {
                return new CraftRequests.Plan(
                    ItemQueryText.of(CraftParams.requiredNonBlank(params, "item")),
                    CraftParams.requiredPositiveInt(params, "count"));
            }

            @Override
            public CraftPlan invoke(CraftRequests.Plan request, RpcContext ctx) {
                try {
                    return engine.plan(request);
                } catch (TeaException e) {
                    throw new RpcException(e.code, e.getMessage());
                }
            }

            @Override
            public JsonElement encode(CraftPlan result) {
                return CraftViews.plan(result, lookup);
            }
        });
        registry.register("craft.order", new RpcMethod<CraftRequests.Order, CraftResults.Order>() {

            @Override
            public CraftRequests.Order parse(Params params) {
                ItemQueryText item = ItemQueryText.of(CraftParams.requiredNonBlank(params, "item"));
                int count = CraftParams.requiredPositiveInt(params, "count");
                Params to = params.requireObject("to");
                String handle = CraftParams.requiredNonBlank(to, "handle");
                Integer slot = CraftParams.optionalNonNegativeInt(to, "slot");
                return new CraftRequests.Order(item, count, handle, slot);
            }

            @Override
            public CraftResults.Order invoke(CraftRequests.Order request, RpcContext ctx) {
                try {
                    CraftResults.Order result = engine.order(request);
                    if (result.jobId == null) {
                        CraftPlan plan = result.plan;
                        JsonObject data = new JsonObject();
                        JsonArray missing = new JsonArray();
                        for (MissingItem item : plan.missing) missing.add(CraftViews.missing(item, lookup));
                        data.add("missing", missing);
                        throw new RpcException(
                            ErrorCodes.CRAFT_FAILED,
                            "Cannot craft " + describeStack(plan.target, plan.count)
                                + "; missing "
                                + describeMissing(plan.missing),
                            data);
                    }
                    return result;
                } catch (TeaException e) {
                    throw new RpcException(e.code, e.getMessage());
                }
            }

            @Override
            public JsonElement encode(CraftResults.Order result) {
                JsonObject out = new JsonObject();
                out.addProperty("jobId", result.jobId);
                return out;
            }
        });
    }

    private static String describeStack(ItemStackData stack, int count) {
        return count + "x " + ItemLookup.formatItem(stack.item, stack.meta);
    }

    private static String describeMissing(java.util.List<MissingItem> missing) {
        StringBuilder sb = new StringBuilder();
        if (missing != null) {
            boolean first = true;
            for (MissingItem item : missing) {
                if (!first) sb.append(", ");
                first = false;
                sb.append(item.toString());
            }
        }
        return sb.toString();
    }
}
