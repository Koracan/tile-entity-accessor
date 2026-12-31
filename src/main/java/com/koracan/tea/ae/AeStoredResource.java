package com.koracan.tea.ae;

import com.google.gson.JsonObject;
import com.koracan.tea.model.FluidStackData;
import com.koracan.tea.model.ItemLookup;
import com.koracan.tea.model.ItemQuery;
import com.koracan.tea.model.ItemStackData;

/** One stored AE resource (item or fluid) with its 64-bit stored count and craftable flag. */
public final class AeStoredResource {

    public final String kind;
    public final ItemStackData item;
    public final FluidStackData fluid;
    public final long count;
    public final boolean craftable;

    private AeStoredResource(String kind, ItemStackData item, FluidStackData fluid, long count, boolean craftable) {
        this.kind = kind;
        this.item = item;
        this.fluid = fluid;
        this.count = count < 0 ? 0L : count;
        this.craftable = craftable;
    }

    public static AeStoredResource item(ItemStackData data, long count, boolean craftable) {
        if (data == null) return null;
        return new AeStoredResource("item", data, null, count, craftable);
    }

    public static AeStoredResource fluid(FluidStackData data, long count, boolean craftable) {
        if (data == null) return null;
        return new AeStoredResource("fluid", null, data, count, craftable);
    }

    public boolean isItem() {
        return "item".equals(kind);
    }

    public boolean isFluid() {
        return "fluid".equals(kind);
    }

    public String key() {
        if (isItem()) return AeResourceViews.key(item);
        if (isFluid()) return AeResourceViews.key(fluid);
        return "";
    }

    public boolean matchesQuery(String query, ItemLookup lookup) {
        if (query == null || query.isEmpty()) return true;
        if (isItem()) return AeResourceViews.matchesItemQuery(item, query, lookup);
        if (isFluid()) return AeResourceViews.matchesFluidQuery(fluid, query);
        return false;
    }

    public boolean matchesQueryCompiled(ItemQuery.Compiled query) {
        if (query == null || query.isMatchAll()) return true;
        if (isItem()) return AeResourceViews.matchesItemQueryCompiled(item, query);
        if (isFluid()) return AeResourceViews.matchesFluidQueryCompiled(fluid, query);
        return false;
    }

    public JsonObject toJson(boolean includeNbt, ItemLookup lookup) {
        JsonObject out;
        if (isItem()) {
            out = AeResourceViews.itemToJson(item, count, includeNbt, lookup);
        } else if (isFluid()) {
            out = AeResourceViews.fluidToJson(fluid, count);
        } else {
            out = new JsonObject();
        }
        if (out != null && craftable) out.addProperty("craftable", true);
        return out;
    }

    public AeStoredResource mergedWith(AeStoredResource other) {
        if (other == null) return this;
        if (!isItem() || !other.isItem()) {
            if (!isFluid() || !other.isFluid()) return this;
        }
        long sum;
        if (other.count > Long.MAX_VALUE - count) {
            sum = Long.MAX_VALUE;
        } else {
            sum = count + other.count;
        }
        boolean craft = craftable || other.craftable;
        return isItem() ? AeStoredResource.item(item, sum, craft) : AeStoredResource.fluid(fluid, sum, craft);
    }
}
