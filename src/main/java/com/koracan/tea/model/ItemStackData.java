package com.koracan.tea.model;

import com.google.gson.JsonObject;

/** Pure-data description of an item stack, independent of Minecraft classes. */
public final class ItemStackData {

    /** Registry name, e.g. "minecraft:coal". */
    public final String item;
    public final int meta;
    public final int count;
    /** Human readable display name (English), may be empty. */
    public final String display;
    /** Full NBT as JSON, or null when the stack has no tag. */
    public final JsonObject nbt;
    /** Hex digest of the canonical NBT serialization, empty string when no tag. */
    public final String nbtDigest;
    /** True when the underlying stack carries non-empty NBT (even if the JSON/digest has not been materialized yet). */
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

    /** Same item type, ignoring stack size. */
    public boolean sameItem(ItemStackData other) {
        if (other == null) return false;
        return item.equals(other.item) && meta == other.meta && nbtDigest.equals(other.nbtDigest);
    }

    /** True when NBT identity (digest) is known; false for a lightweight peek of a tagged stack. */
    public boolean hasNbtIdentity() {
        return !hasNbt || !nbtDigest.isEmpty();
    }

    /** True when the full NBT JSON is available for reconstructing the stack. */
    public boolean hasNbtJson() {
        return !hasNbt || nbt != null;
    }

    /** Compact JSON representation. NBT is only included when includeNbt is true. */
    public JsonObject toJson(boolean includeNbt) {
        JsonObject o = new JsonObject();
        o.addProperty("item", ItemAliases.abbreviate(item));
        if (meta != 0) o.addProperty("meta", meta);
        o.addProperty("count", count);
        if (!display.isEmpty()) o.addProperty("display", display);
        String displayZh = ItemNameIndex.current()
            .displayZhFor(item, meta, hasNbt);
        if (!displayZh.isEmpty()) o.addProperty("displayZh", displayZh);
        if (includeNbt && nbt != null) o.add("nbt", nbt);
        if (!nbtDigest.isEmpty()) o.addProperty("nbtDigest", nbtDigest);
        return o;
    }

    @Override
    public String toString() {
        return count + "x " + ItemAliases.format(item, meta) + (display.isEmpty() ? "" : " (" + display + ")");
    }
}
