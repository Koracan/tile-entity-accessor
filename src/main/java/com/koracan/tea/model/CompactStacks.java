package com.koracan.tea.model;

import java.util.LinkedHashMap;
import java.util.Map;

import com.google.gson.JsonObject;

/** Shared compact stack token formatting (protocol v6 compact-results). */
public final class CompactStacks {

    private CompactStacks() {}

    /** Item identity key: {@code item[@meta]}, omitting {@code @0}. */
    public static String itemKey(ItemStackData data) {
        if (data == null) return "";
        return data.item.externalId(data.meta);
    }

    /** Item identity key including NBT digest: {@code item[@meta][!digest]}. */
    public static String itemKeyWithDigest(ItemStackData data) {
        if (data == null) return "";
        String key = itemKey(data);
        String digest = data.nbtDigest;
        if (digest != null && !digest.isEmpty()) key = key + "!" + digest;
        return key;
    }

    /** Item stack token: {@code item[@meta][*count][!digest]}. */
    public static String itemToken(ItemStackData data, long count) {
        if (data == null) return "";
        StringBuilder sb = new StringBuilder(itemKey(data));
        if (count != 1) sb.append('*')
            .append(count);
        String digest = data.nbtDigest;
        if (digest != null && !digest.isEmpty()) sb.append('!')
            .append(digest);
        return sb.toString();
    }

    /** Fluid identity key: {@code ~fluidName}. */
    public static String fluidKey(FluidStackData data) {
        if (data == null) return "";
        return "~" + data.fluid;
    }

    /** Fluid stack token: {@code ~fluidName*amount} (amount always present). */
    public static String fluidToken(FluidStackData data, long amount) {
        if (data == null) return "";
        return "~" + data.fluid + "*" + amount;
    }

    public static String appendCraftable(String token, boolean craftable) {
        String base = token == null ? "" : token;
        return craftable ? base + "+" : base;
    }

    public static String appendInlineName(String token, String name) {
        String base = token == null ? "" : token;
        if (name == null || name.isEmpty()) return base;
        return base + "|" + name;
    }

    /** Appends {@code ?chance} only when the raw chance is below {@code fullChance}. */
    public static String appendChance(String token, int rawChance, int fullChance) {
        String base = token == null ? "" : token;
        if (fullChance <= 0 || rawChance >= fullChance) return base;
        return base + "?" + Double.toString(rawChance / (double) fullChance);
    }

    /** Preferred display name: Chinese display name when non-empty, otherwise the item display name. */
    public static String itemDisplayName(ItemStackData data, ItemLookup lookup) {
        if (data == null) return "";
        if (lookup != null) {
            boolean tagged = data.hasNbt || data.nbt != null || (data.nbtDigest != null && !data.nbtDigest.isEmpty());
            String displayZh = lookup.displayZh(data.item, data.meta, tagged);
            if (displayZh != null && !displayZh.isEmpty()) return displayZh;
        }
        return data.display == null ? "" : data.display;
    }

    public static String fluidDisplayName(FluidStackData data) {
        if (data == null || data.display == null) return "";
        return data.display;
    }

    /** Response-level names dictionary: identity key to single display name in first-appearance order. */
    public static final class Names {

        private final Map<String, String> names = new LinkedHashMap<String, String>();

        public void addItem(ItemStackData data, String name) {
            add(itemKey(data), name);
        }

        public void addFluid(FluidStackData data, String name) {
            add(fluidKey(data), name);
        }

        public void add(String key, String name) {
            if (key == null || key.isEmpty()) return;
            if (name == null || name.isEmpty()) return;
            if (!names.containsKey(key)) names.put(key, name);
        }

        public boolean isEmpty() {
            return names.isEmpty();
        }

        public void addTo(JsonObject out) {
            if (out == null || names.isEmpty()) return;
            JsonObject obj = new JsonObject();
            for (Map.Entry<String, String> entry : names.entrySet()) {
                obj.addProperty(entry.getKey(), entry.getValue());
            }
            out.add("names", obj);
        }
    }
}
