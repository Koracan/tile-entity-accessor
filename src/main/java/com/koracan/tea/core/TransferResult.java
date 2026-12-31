package com.koracan.tea.core;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.koracan.tea.model.ItemLookup;
import com.koracan.tea.model.ItemStackData;

/** Outcome of a transfer simulation or apply. */
public final class TransferResult {

    public final int moved;
    public final boolean dryRun;
    /** Moved amounts per item type, sorted deterministically. */
    public final List<ItemStackData> items;
    /** Remaining insertable capacity in the target selection after the transfer. */
    public final int toCapacityLeft;

    public TransferResult(int moved, boolean dryRun, List<ItemStackData> items, int toCapacityLeft) {
        this.moved = moved;
        this.dryRun = dryRun;
        this.items = items == null ? Collections.<ItemStackData>emptyList()
            : Collections.unmodifiableList(new ArrayList<ItemStackData>(items));
        this.toCapacityLeft = toCapacityLeft;
    }

    public JsonObject toJson(ItemLookup lookup) {
        JsonObject o = new JsonObject();
        o.addProperty("moved", moved);
        o.addProperty("dryRun", dryRun);
        JsonArray array = new JsonArray();
        for (ItemStackData stack : items) {
            array.add(stack.toJson(false, lookup));
        }
        o.add("items", array);
        o.addProperty("toCapacityLeft", toCapacityLeft);
        return o;
    }
}
