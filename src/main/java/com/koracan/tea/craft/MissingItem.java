package com.koracan.tea.craft;

import com.google.gson.JsonObject;
import com.koracan.tea.model.ItemLookup;
import com.koracan.tea.model.ItemStackData;

/** A leaf item or ore dictionary entry that is missing to make a plan feasible. */
public final class MissingItem {

    /** Item prototype with {@link #count} as its stack count; null for an ore dictionary requirement. */
    public final ItemStackData item;
    /** Missing ore dictionary name, or null for an exact item requirement. */
    public final String ore;
    public final int count;

    public MissingItem(ItemStackData item, int count) {
        this.count = count;
        this.item = item == null ? new ItemStackData("unknown", 0, count, "", null, "") : item.withCount(count);
        this.ore = null;
    }

    private MissingItem(String ore, int count) {
        this.item = null;
        this.ore = ore;
        this.count = count;
    }

    public static MissingItem ore(String oreName, int count) {
        return new MissingItem(oreName, count);
    }

    public JsonObject toJson(ItemLookup lookup) {
        JsonObject o = new JsonObject();
        if (ore != null) o.addProperty("ore", ore);
        else o.add("item", item.toJson(false, lookup));
        o.addProperty("count", count);
        return o;
    }

    @Override
    public String toString() {
        if (ore != null) return count + "x ore:" + ore;
        return count + "x " + ItemLookup.formatItem(item.item, item.meta);
    }
}
