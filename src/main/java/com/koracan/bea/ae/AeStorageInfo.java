package com.koracan.bea.ae;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.koracan.bea.model.ItemStackData;

/** Aggregated ME item storage snapshot; entries with the same item identity have their counts summed. */
public final class AeStorageInfo {

    public final List<ItemStackData> items;
    public final int totalTypes;

    private AeStorageInfo(List<ItemStackData> items) {
        this.items = Collections.unmodifiableList(new ArrayList<ItemStackData>(items));
        this.totalTypes = this.items.size();
    }

    /** Aggregates raw stacks by item identity (item id + meta + NBT digest) and sorts deterministically. */
    public static AeStorageInfo aggregate(List<ItemStackData> raw) {
        Map<String, ItemStackData> merged = new LinkedHashMap<String, ItemStackData>();
        if (raw != null) {
            for (ItemStackData stack : raw) {
                if (stack == null) continue;
                String key = stack.item + "\u0000" + stack.meta + "\u0000" + stack.nbtDigest;
                ItemStackData existing = merged.get(key);
                if (existing == null) {
                    merged.put(key, stack);
                } else {
                    merged.put(key, existing.withCount(saturatedAdd(existing.count, stack.count)));
                }
            }
        }
        List<ItemStackData> sorted = new ArrayList<ItemStackData>(merged.values());
        Collections.sort(sorted, new Comparator<ItemStackData>() {

            @Override
            public int compare(ItemStackData a, ItemStackData b) {
                int cmp = a.item.compareTo(b.item);
                if (cmp != 0) return cmp;
                if (a.meta != b.meta) return a.meta < b.meta ? -1 : 1;
                cmp = a.nbtDigest.compareTo(b.nbtDigest);
                if (cmp != 0) return cmp;
                return a.display.compareTo(b.display);
            }
        });
        return new AeStorageInfo(sorted);
    }

    public static int saturatedAdd(int a, int b) {
        long sum = (long) a + (long) b;
        if (sum > Integer.MAX_VALUE) return Integer.MAX_VALUE;
        if (sum < Integer.MIN_VALUE) return Integer.MIN_VALUE;
        return (int) sum;
    }

    public JsonObject toJson(boolean includeNbt) {
        JsonObject o = new JsonObject();
        JsonArray arr = new JsonArray();
        for (ItemStackData stack : items) {
            arr.add(stack.toJson(includeNbt));
        }
        o.add("items", arr);
        o.addProperty("totalTypes", totalTypes);
        return o;
    }
}
