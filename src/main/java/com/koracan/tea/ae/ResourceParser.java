package com.koracan.tea.ae;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.koracan.tea.mc.NbtJson;
import com.koracan.tea.model.ErrorCodes;
import com.koracan.tea.model.ItemId;
import com.koracan.tea.model.ItemLookup;
import com.koracan.tea.model.ItemQueryText;
import com.koracan.tea.rpc.Params;

public final class ResourceParser {

    private final ItemLookup lookup;

    public ResourceParser(ItemLookup lookup) {
        this.lookup = lookup == null ? ItemLookup.empty() : lookup;
    }

    public ResourceRef parseKey(Params key, String path) {
        String p = path == null || path.isEmpty() ? "resource" : path;
        String kind = key.requireString("kind");
        if ("item".equals(kind)) {
            ItemQueryText itemQuery = ItemQueryText.of(key.requireNonEmptyString("item"));
            boolean metaGiven = key.has("meta");
            int meta = 0;
            if (metaGiven) {
                meta = key.requireInt("meta");
                if (meta < 0) throw ErrorCodes.invalidParams("parameter '" + p + ".meta' must be >= 0");
            }
            String digest = key.has("nbtDigest") ? key.requireString("nbtDigest") : "";
            ItemLookup.ResolvedItem resolved = lookup.resolveItem(itemQuery, metaGiven, meta, true);
            ItemId item = ItemId.fromExternal(itemQuery.expanded());
            if (resolved != null) {
                item = resolved.item;
                meta = resolved.meta;
            }
            return ResourceRef.item(item, meta, digest);
        }
        if ("fluid".equals(kind)) {
            return ResourceRef.fluid(key.requireNonEmptyString("fluid"));
        }
        throw ErrorCodes.invalidParams("parameter '" + p + ".kind' must be \"item\" or \"fluid\"");
    }

    public ResourceStack parseSpec(Params spec, String path, long defaultCount, boolean itemsOnly) {
        String p = path == null || path.isEmpty() ? "resource" : path;
        String kind;
        if (spec.has("kind")) {
            kind = spec.requireString("kind");
            if (!"item".equals(kind) && !"fluid".equals(kind)) {
                throw ErrorCodes.invalidParams("parameter '" + p + ".kind' must be \"item\" or \"fluid\"");
            }
        } else {
            boolean hasItem = spec.has("item");
            boolean hasFluid = spec.has("fluid");
            if (hasItem && !hasFluid) {
                kind = "item";
            } else if (hasFluid && !hasItem) {
                kind = "fluid";
            } else {
                throw ErrorCodes.invalidParams("parameter '" + p + ".kind' is required");
            }
        }
        if ("item".equals(kind)) return parseItemSpec(spec, p, defaultCount, itemsOnly);
        if (itemsOnly) {
            throw ErrorCodes.invalidParams("parameter '" + p + "' must be an item ResourceSpec, not a fluid");
        }
        return parseFluidSpec(spec, p, defaultCount);
    }

    private ResourceStack parseItemSpec(Params spec, String p, long defaultCount, boolean itemsOnly) {
        String rawItem = spec.requireNonEmptyString("item");
        ItemQueryText itemQuery = ItemQueryText.of(rawItem);
        boolean metaGiven = spec.has("meta");
        int meta = 0;
        if (metaGiven) {
            meta = spec.requireInt("meta");
            if (meta < 0) throw ErrorCodes.invalidParams("parameter '" + p + ".meta' must be >= 0");
        }
        long count = defaultCount;
        if (spec.has("count")) count = spec.requireLong("count");
        if (count <= 0) throw ErrorCodes.invalidParams("parameter '" + p + ".count' must be a positive integer");
        JsonObject nbt = null;
        String digest = "";
        if (spec.has("nbt")) {
            JsonElement nbtElement = spec.requireElement("nbt");
            if (nbtElement == null || !nbtElement.isJsonObject()) {
                throw ErrorCodes.invalidParams("parameter '" + p + ".nbt' must be a typed NBT JSON object");
            }
            nbt = nbtElement.getAsJsonObject();
            try {
                NbtJson.toNbt(nbt);
            } catch (RuntimeException e) {
                throw ErrorCodes
                    .invalidParams("parameter '" + p + ".nbt' is not valid typed NBT JSON: " + e.getMessage());
            }
            digest = NbtJson.digest(nbt);
        } else if (spec.has("nbtDigest")) {
            String provided = spec.requireString("nbtDigest");
            if (!provided.isEmpty()) {
                throw ErrorCodes
                    .invalidParams("parameter '" + p + ".nbtDigest' cannot reconstruct an item stack without 'nbt'");
            }
        }
        ItemLookup.ResolvedItem resolved = lookup.resolveItem(itemQuery, metaGiven, meta, false);
        if (resolved == null) {
            throw ErrorCodes.invalidParams("unknown item '" + itemQuery.external() + "' in parameter '" + p + ".item'");
        }
        return ResourceStack.item(resolved.item, resolved.meta, count, nbt, digest, "");
    }

    private static ResourceStack parseFluidSpec(Params spec, String p, long defaultCount) {
        String fluid = spec.requireNonEmptyString("fluid");
        long amount = defaultCount;
        if (spec.has("amount")) {
            amount = spec.requireLong("amount");
        } else if (spec.has("count")) {
            amount = spec.requireLong("count");
        }
        if (amount <= 0) throw ErrorCodes.invalidParams("parameter '" + p + ".amount' must be a positive integer");
        return ResourceStack.fluid(fluid, amount, "");
    }
}
