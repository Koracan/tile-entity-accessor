package com.koracan.tea.ae;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraftforge.fluids.Fluid;
import net.minecraftforge.fluids.FluidRegistry;
import net.minecraftforge.fluids.FluidStack;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.koracan.tea.core.JsonParams;
import com.koracan.tea.mc.NbtJson;
import com.koracan.tea.model.ErrorCodes;
import com.koracan.tea.model.FluidQuery;
import com.koracan.tea.model.FluidStackData;
import com.koracan.tea.model.ItemAliases;
import com.koracan.tea.model.ItemNameIndex;
import com.koracan.tea.model.ItemQuery;
import com.koracan.tea.model.ItemStackData;
import com.koracan.tea.rpc.RpcException;

/**
 * Pure item/fluid resource view helpers (JSON views, keys, queries, key/spec parsing) shared by
 * {@link AeResourceJson} and unit tests. No AE types in method signatures so it is testable on the plain test
 * classpath.
 */
public final class AeResourceViews {

    private AeResourceViews() {}

    public static JsonObject itemToJson(ItemStackData data, long count, boolean includeNbt) {
        if (data == null) return null;
        JsonObject o = new JsonObject();
        o.addProperty("kind", "item");
        o.addProperty("item", ItemAliases.abbreviate(data.item));
        if (data.meta != 0) o.addProperty("meta", data.meta);
        o.addProperty("count", count);
        if (!data.display.isEmpty()) o.addProperty("display", data.display);
        boolean tagged = data.hasNbt || data.nbt != null || (data.nbtDigest != null && !data.nbtDigest.isEmpty());
        String displayZh = ItemNameIndex.current()
            .displayZhFor(data.item, data.meta, tagged);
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

    /** Fluid view with an explicit 64-bit amount (AE fluid stack sizes are longs). */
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

    public static boolean matchesItemQuery(ItemStackData data, String query) {
        if (query == null || query.isEmpty()) return true;
        return data != null && ItemQuery.matches(data, query);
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

    public static JsonObject parseKey(JsonObject key, String path) {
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
            ResolvedItem resolved = resolveItemQuery(item, metaGiven, meta, true);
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

    /** Minimal Minecraft/Forge prototype produced by spec validation, ready for AE stack conversion. */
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

    public static ParsedStack parseStackSpec(JsonObject spec, long defaultCount, String path) {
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
        if ("item".equals(kind)) return parseItemSpec(spec, defaultCount, p);
        return parseFluidSpec(spec, defaultCount, p);
    }

    private static ParsedStack parseItemSpec(JsonObject spec, long defaultCount, String p) {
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

        ResolvedItem resolved = resolveItemQuery(item, metaGiven, meta, false);
        if (resolved == null) {
            throw JsonParams
                .invalid("unknown item '" + ItemAliases.abbreviateQuery(item) + "' in parameter '" + p + ".item'");
        }
        Object obj = lookupItem(resolved.item);
        if (!(obj instanceof Item)) {
            throw JsonParams
                .invalid("unknown item '" + ItemAliases.abbreviateQuery(item) + "' in parameter '" + p + ".item'");
        }
        ItemStack mcStack = new ItemStack((Item) obj, 1, resolved.meta);
        if (tag != null) mcStack.setTagCompound(tag);
        return new ParsedStack("item", mcStack, null, count);
    }

    private static final class ResolvedItem {

        final String item;
        final int meta;

        ResolvedItem(String item, int meta) {
            this.item = item;
            this.meta = meta;
        }
    }

    private static Object lookupItem(String item) {
        try {
            if (Item.itemRegistry != null) return Item.itemRegistry.getObject(item);
        } catch (RuntimeException ignored) {
            // fall through as unknown
        }
        return null;
    }

    /**
     * Resolves either an exact registry name or a localized item name from the loaded item panel index. Returns null
     * when no exact registry item is found and no alias matches. When {@code allowRaw} is true, an unmatched query is
     * also returned as-is (used by ResourceKey parsing, which historically does not validate registry existence).
     */
    private static ResolvedItem resolveItemQuery(String query, boolean metaGiven, int meta, boolean allowRaw) {
        query = ItemAliases.expandQuery(query);
        Object raw = lookupItem(query);
        if (raw instanceof Item) return new ResolvedItem(query, metaGiven ? meta : 0);
        Integer metaFilter = metaGiven ? Integer.valueOf(meta) : null;
        List<ItemNameIndex.Match> matches = ItemNameIndex.current()
            .bestMatches(query, metaFilter);
        if (matches.isEmpty()) {
            return allowRaw ? new ResolvedItem(query, metaGiven ? meta : 0) : null;
        }
        Map<String, ItemNameIndex.Entry> distinct = new LinkedHashMap<String, ItemNameIndex.Entry>();
        for (ItemNameIndex.Match match : matches) {
            ItemNameIndex.Entry entry = match.entry;
            String key = entry.item + "\u0000" + entry.meta;
            if (!distinct.containsKey(key)) distinct.put(key, entry);
        }
        if (distinct.size() > 1) {
            JsonArray data = new JsonArray();
            StringBuilder names = new StringBuilder();
            for (ItemNameIndex.Entry entry : distinct.values()) {
                data.add(entry.toJson());
                if (names.length() > 0) names.append(", ");
                names.append(ItemAliases.format(entry.item, entry.meta));
                names.append(" (")
                    .append(entry.displayZh)
                    .append(")");
            }
            throw new RpcException(
                ErrorCodes.AMBIGUOUS,
                "Ambiguous item query '" + ItemAliases.abbreviateQuery(query) + "' matches " + names,
                data);
        }
        ItemNameIndex.Entry chosen = distinct.values()
            .iterator()
            .next();
        if (!(lookupItem(chosen.item) instanceof Item)) {
            return allowRaw ? new ResolvedItem(query, metaGiven ? meta : 0) : null;
        }
        return new ResolvedItem(chosen.item, metaGiven ? meta : chosen.meta);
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
