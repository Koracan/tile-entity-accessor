package com.koracan.tea.craft;

import com.google.gson.JsonObject;
import com.koracan.tea.model.ItemAliases;
import com.koracan.tea.model.ItemStackData;

/** A leaf item that is missing to make a plan feasible. */
public final class MissingItem {

    /** Item prototype, with {@link #count} as its stack count. */
    public final ItemStackData item;
    public final int count;

    public MissingItem(ItemStackData item, int count) {
        this.count = count;
        this.item = item == null ? new ItemStackData("unknown", 0, count, "", null, "") : item.withCount(count);
    }

    public JsonObject toJson() {
        JsonObject o = new JsonObject();
        o.add("item", item.toJson(false));
        o.addProperty("count", count);
        return o;
    }

    @Override
    public String toString() {
        return count + "x " + ItemAliases.format(item.item, item.meta);
    }
}
