package com.koracan.tea.ae;

import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraftforge.fluids.Fluid;
import net.minecraftforge.fluids.FluidRegistry;
import net.minecraftforge.fluids.FluidStack;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.koracan.tea.core.JsonParams;
import com.koracan.tea.mc.NbtJson;
import com.koracan.tea.model.FluidQuery;
import com.koracan.tea.model.FluidStackData;
import com.koracan.tea.model.ItemLookup;
import com.koracan.tea.model.ItemQuery;
import com.koracan.tea.model.ItemStackData;

public final class AeResourceViews {

    private AeResourceViews() {}

    public static JsonObject itemToJson(ItemStackData data, long count, boolean includeNbt, ItemLookup lookup) {
        if (data == null) return null;
        JsonObject o = new JsonObject();
        o.addProperty("kind", "item");
        o.addProperty("item", data.item);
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

    public static String key(ItemStackData stack) {
        if (stack == null) return "";
        String digest = stack.nbtDigest == null ? "" : stack.nbtDigest;
        return stack.item + "\u0000" + stack.meta + "\u0000" + digest;
    }

    public static String key(FluidStackData fluid) {
        if (fluid == null) return "";
        return fluid.fluid == null ? "" : fluid.fluid;
    }

    public static boolean matchesItemQuery(ItemStackData data, String query, ItemLookup lookup) {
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

    public static JsonObject parseKey(JsonObject key, String path, ItemLookup lookup) {
        String p = path == null || path.isEmpty() ? "resource" : path;
        if (key == null) throw JsonParams.invalid("parameter '" + p + "' must be an object");
        String kind = JsonParams.requireString(key, "kind", p + ".kind");
        JsonObject out = new JsonObject();
        if ("item".equals(kind)) {
            String item = JsonParams.requireNonEmptyString(key, "item", p + ".item");
            boolean metaGiven = JsonParams.has(key, "meta");
            int meta = 0;
            if (metaGiven) {
                meta = JsonParams.asInt(key.get("meta"), p + ".meta");
                if (meta < 0) throw JsonParams.invalid("parameter '" + p + ".meta' must be >= 0");
            }
            String digest = "";
            if (JsonParams.has(key, "nbtDigest")) {
                digest = JsonParams.requireString(key, "nbtDigest", p + ".nbtDigest");
            }
            ItemLookup.ResolvedItem resolved = lookup.resolveItem(item, metaGiven, meta, true);
            if (resolved != null) {
                item = resolved.item;
                meta = resolved.meta;
            }
            out.addProperty("kind", "item");
            out.addProperty("item", item);
            if (meta != 0) out.addProperty("meta", meta);
            if (!digest.isEmpty()) out.addProperty("nbtDigest", digest);
            return out;
        }
        if ("fluid".equals(kind)) {
            String fluid = JsonParams.requireNonEmptyString(key, "fluid", p + ".fluid");
            out.addProperty("kind", "fluid");
            out.addProperty("fluid", fluid);
            return out;
        }
        throw JsonParams.invalid("parameter '" + p + ".kind' must be \"item\" or \"fluid\"");
    }

    public static final class ParsedStack {

        public final String kind;
        public final ItemStack itemStack;
        public final FluidStack fluidStack;
        public final long count;

        ParsedStack(String kind, ItemStack itemStack, FluidStack fluidStack, long count) {
            this.kind = kind;
            this.itemStack = itemStack;
            this.fluidStack = fluidStack;
            this.count = count;
        }
    }

    public static ParsedStack parseStackSpec(JsonObject spec, long defaultCount, String path, ItemLookup lookup) {
        String p = path == null || path.isEmpty() ? "resource" : path;
        if (spec == null) throw JsonParams.invalid("parameter '" + p + "' must be an object");
        String kind;
        if (JsonParams.has(spec, "kind")) {
            kind = JsonParams.requireString(spec, "kind", p + ".kind");
            if (!"item".equals(kind) && !"fluid".equals(kind)) {
                throw JsonParams.invalid("parameter '" + p + ".kind' must be \"item\" or \"fluid\"");
            }
        } else {
            boolean hasItem = JsonParams.has(spec, "item");
            boolean hasFluid = JsonParams.has(spec, "fluid");
            if (hasItem && !hasFluid) {
                kind = "item";
            } else if (hasFluid && !hasItem) {
                kind = "fluid";
            } else {
                throw JsonParams.invalid("parameter '" + p + ".kind' is required");
            }
        }
        if ("item".equals(kind)) return parseItemSpec(spec, defaultCount, p, lookup);
        return parseFluidSpec(spec, defaultCount, p);
    }

    private static ParsedStack parseItemSpec(JsonObject spec, long defaultCount, String p, ItemLookup lookup) {
        String item = JsonParams.requireNonEmptyString(spec, "item", p + ".item");
        boolean metaGiven = JsonParams.has(spec, "meta");
        int meta = 0;
        if (metaGiven) {
            meta = JsonParams.asInt(spec.get("meta"), p + ".meta");
            if (meta < 0) throw JsonParams.invalid("parameter '" + p + ".meta' must be >= 0");
        }
        long count = defaultCount;
        if (JsonParams.has(spec, "count")) {
            count = JsonParams.asLong(spec.get("count"), p + ".count");
        }
        if (count <= 0) throw JsonParams.invalid("parameter '" + p + ".count' must be a positive integer");

        NBTTagCompound tag = null;
        if (JsonParams.has(spec, "nbt")) {
            JsonElement nbtEl = spec.get("nbt");
            if (!nbtEl.isJsonObject()) {
                throw JsonParams.invalid("parameter '" + p + ".nbt' must be a typed NBT JSON object");
            }
            try {
                tag = NbtJson.toNbt(nbtEl.getAsJsonObject());
            } catch (RuntimeException e) {
                throw JsonParams.invalid("parameter '" + p + ".nbt' is not valid typed NBT JSON: " + e.getMessage());
            }
        } else if (JsonParams.has(spec, "nbtDigest")) {
            String digest = JsonParams.requireString(spec, "nbtDigest", p + ".nbtDigest");
            if (!digest.isEmpty()) {
                throw JsonParams
                    .invalid("parameter '" + p + ".nbtDigest' cannot reconstruct an item stack without 'nbt'");
            }
        }

        ItemLookup.ResolvedItem resolved = lookup.resolveItem(item, metaGiven, meta, false);
        if (resolved == null) {
            throw JsonParams.invalid("unknown item '" + item + "' in parameter '" + p + ".item'");
        }
        Object obj = lookupItem(resolved.item);
        if (!(obj instanceof Item)) {
            throw JsonParams.invalid("unknown item '" + item + "' in parameter '" + p + ".item'");
        }
        ItemStack mcStack = new ItemStack((Item) obj, 1, resolved.meta);
        if (tag != null) mcStack.setTagCompound(tag);
        return new ParsedStack("item", mcStack, null, count);
    }

    private static Object lookupItem(String item) {
        try {
            if (Item.itemRegistry != null) return Item.itemRegistry.getObject(item);
        } catch (RuntimeException ignored) {
            return null;
        }
        return null;
    }

    private static ParsedStack parseFluidSpec(JsonObject spec, long defaultCount, String p) {
        String fluidName = JsonParams.requireNonEmptyString(spec, "fluid", p + ".fluid");
        long amount = defaultCount;
        if (JsonParams.has(spec, "amount")) {
            amount = JsonParams.asLong(spec.get("amount"), p + ".amount");
        } else if (JsonParams.has(spec, "count")) {
            amount = JsonParams.asLong(spec.get("count"), p + ".count");
        }
        if (amount <= 0) throw JsonParams.invalid("parameter '" + p + ".amount' must be a positive integer");
        Fluid fluid;
        try {
            fluid = FluidRegistry.getFluid(fluidName);
        } catch (RuntimeException | LinkageError e) {
            fluid = null;
        }
        if (fluid == null) {
            throw JsonParams.invalid("unknown fluid '" + fluidName + "' in parameter '" + p + ".fluid'");
        }
        return new ParsedStack("fluid", null, new FluidStack(fluid, 1), amount);
    }
}
