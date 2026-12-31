package com.koracan.tea.ae;

import com.google.gson.JsonObject;
import com.koracan.tea.mc.NbtJson;
import com.koracan.tea.model.FluidQuery;
import com.koracan.tea.model.FluidStackData;
import com.koracan.tea.model.ItemLookup;
import com.koracan.tea.model.ItemQuery;
import com.koracan.tea.model.ItemQueryText;
import com.koracan.tea.model.ItemStackData;

public final class AeResourceViews {

    private AeResourceViews() {}

    public static JsonObject itemToJson(ItemStackData data, long count, boolean includeNbt, ItemLookup lookup) {
        if (data == null) return null;
        JsonObject o = new JsonObject();
        o.addProperty("kind", "item");
        o.addProperty("item", data.item.externalId());
        if (data.meta != 0) o.addProperty("meta", data.meta);
        o.addProperty("count", count);
        if (!data.display.isEmpty()) o.addProperty("display", data.display);
        boolean tagged = data.hasNbt || data.nbt != null || (data.nbtDigest != null && !data.nbtDigest.isEmpty());
        String displayZh = lookup == null ? "" : lookup.displayZh(data.item, data.meta, tagged);
        if (!displayZh.isEmpty()) o.addProperty("displayZh", displayZh);
        if (includeNbt && data.nbt != null) o.add("nbt", data.nbt);
        String digest = data.nbtDigest;
        if ((digest == null || digest.isEmpty()) && data.nbt != null) digest = NbtJson.digest(data.nbt);
        if (digest != null && !digest.isEmpty()) o.addProperty("nbtDigest", digest);
        return o;
    }

    public static JsonObject fluidToJson(FluidStackData data) {
        return data == null ? null : fluidToJson(data, data.amount);
    }

    public static JsonObject fluidToJson(FluidStackData data, long amount) {
        if (data == null) return null;
        JsonObject o = new JsonObject();
        o.addProperty("kind", "fluid");
        o.addProperty("fluid", data.fluid);
        o.addProperty("amount", amount);
        if (!data.display.isEmpty()) o.addProperty("display", data.display);
        return o;
    }

    public static JsonObject stackToJson(ResourceStack stack, boolean includeNbt, ItemLookup lookup) {
        if (stack == null) return null;
        if (stack.isItem()) return itemToJson(stack.itemData(), stack.count, includeNbt, lookup);
        if (stack.isFluid()) return fluidToJson(stack.fluidData(), stack.count);
        return null;
    }

    public static JsonObject storedToJson(AeStoredResource resource, boolean includeNbt, ItemLookup lookup) {
        if (resource == null) return null;
        JsonObject out;
        if (resource.isItem()) {
            out = itemToJson(resource.item, resource.count, includeNbt, lookup);
        } else if (resource.isFluid()) {
            out = fluidToJson(resource.fluid, resource.count);
        } else {
            out = new JsonObject();
        }
        if (out != null && resource.craftable) out.addProperty("craftable", true);
        return out;
    }

    public static String key(ItemStackData stack) {
        if (stack == null) return "";
        return ResourceRef.itemKey(stack.item, stack.meta, stack.nbtDigest);
    }

    public static String key(FluidStackData fluid) {
        if (fluid == null) return "";
        return ResourceRef.fluidKey(fluid.fluid);
    }

    public static boolean matchesItemQuery(ItemStackData data, String query, ItemLookup lookup, Object... ignored) {
        if (query == null || query.isEmpty()) return true;
        return matchesItemQuery(data, ItemQueryText.of(query), lookup);
    }

    public static boolean matchesItemQuery(ItemStackData data, ItemQueryText query, ItemLookup lookup) {
        if (query == null || query.isEmpty()) return true;
        return data != null && lookup.matches(data, query);
    }

    public static boolean matchesItemQueryCompiled(ItemStackData data, ItemQuery.Compiled query) {
        if (query == null || query.isMatchAll()) return true;
        return data != null && query.matches(data);
    }

    public static boolean matchesFluidQuery(FluidStackData data, String query) {
        if (query == null || query.isEmpty()) return true;
        return data != null && FluidQuery.matches(data, query);
    }

    public static boolean matchesFluidQueryCompiled(FluidStackData data, ItemQuery.Compiled query) {
        if (query == null || query.isMatchAll()) return true;
        return matchesFluidQuery(data, query.rawQuery());
    }
}
