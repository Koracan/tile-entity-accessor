package com.koracan.tea.model;

import com.google.gson.JsonObject;

public final class ItemStackData {

    public final String item;
    public final int meta;
    public final int count;

    public final String display;

    public final JsonObject nbt;

    public final String nbtDigest;

    public final boolean hasNbt;

    public ItemStackData(String item, int meta, int count, String display, JsonObject nbt, String nbtDigest) {
        this(item, meta, count, display, nbt, nbtDigest, nbt != null || (nbtDigest != null && !nbtDigest.isEmpty()));
    }

    public ItemStackData(String item, int meta, int count, String display, JsonObject nbt, String nbtDigest,
        boolean hasNbt) {
        this.item = item == null ? "" : item;
        this.meta = meta;
        this.count = count;
        this.display = display == null ? "" : display;
        this.nbt = nbt;
        this.nbtDigest = nbtDigest == null ? "" : nbtDigest;
        this.hasNbt = hasNbt;
    }

    public ItemStackData withCount(int newCount) {
        return new ItemStackData(item, meta, newCount, display, nbt, nbtDigest, hasNbt);
    }

    public boolean sameItem(ItemStackData other) {
        if (other == null) return false;
        return item.equals(other.item) && meta == other.meta && nbtDigest.equals(other.nbtDigest);
    }

    public boolean hasNbtIdentity() {
        return !hasNbt || !nbtDigest.isEmpty();
    }

    public boolean hasNbtJson() {
        return !hasNbt || nbt != null;
    }

    public JsonObject toJson(boolean includeNbt, ItemLookup lookup) {
        JsonObject o = new JsonObject();
        o.addProperty("item", item);
        if (meta != 0) o.addProperty("meta", meta);
        o.addProperty("count", count);
        if (!display.isEmpty()) o.addProperty("display", display);
        String displayZh = lookup == null ? "" : lookup.displayZh(item, meta, hasNbt);
        if (!displayZh.isEmpty()) o.addProperty("displayZh", displayZh);
        if (includeNbt && nbt != null) o.add("nbt", nbt);
        if (!nbtDigest.isEmpty()) o.addProperty("nbtDigest", nbtDigest);
        return o;
    }

    @Override
    public String toString() {
        return count + "x " + ItemLookup.formatItem(item, meta) + (display.isEmpty() ? "" : " (" + display + ")");
    }
}
