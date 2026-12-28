package com.koracan.bea.core;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import com.koracan.bea.model.ItemStackData;

/** Helpers for aggregating item stacks by identity (item + meta + NBT digest). */
public final class ItemStacks {

    private static final Comparator<ItemStackData> ORDER = new Comparator<ItemStackData>() {

        @Override
        public int compare(ItemStackData a, ItemStackData b) {
            int c = a.item.compareTo(b.item);
            if (c != 0) return c;
            c = Integer.compare(a.meta, b.meta);
            if (c != 0) return c;
            return a.nbtDigest.compareTo(b.nbtDigest);
        }
    };

    private ItemStacks() {}

    /** Stable identity key for {@link ItemStackData#sameItem(ItemStackData)}. */
    public static String identityKey(ItemStackData stack) {
        return stack.item + '\u0000' + stack.meta + '\u0000' + stack.nbtDigest;
    }

    /** Combines stacks of the same item type, summing counts; drops null or empty stacks. Sorted deterministically. */
    public static List<ItemStackData> aggregate(Collection<ItemStackData> stacks) {
        Map<String, ItemStackData> byKey = new LinkedHashMap<String, ItemStackData>();
        if (stacks != null) {
            for (ItemStackData stack : stacks) {
                if (stack == null || stack.count <= 0) continue;
                add(byKey, stack, stack.count);
            }
        }
        return sorted(byKey.values());
    }

    /** Adds count of prototype's item type to the accumulator map keyed by {@link #identityKey(ItemStackData)}. */
    public static void add(Map<String, ItemStackData> byKey, ItemStackData prototype, int count) {
        if (prototype == null || count <= 0) return;
        String key = identityKey(prototype);
        ItemStackData existing = byKey.get(key);
        if (existing == null) byKey.put(key, prototype.withCount(count));
        else byKey.put(key, existing.withCount(existing.count + count));
    }

    /** Returns a new list sorted by item, meta and NBT digest. */
    public static List<ItemStackData> sorted(Collection<ItemStackData> stacks) {
        List<ItemStackData> out = new ArrayList<ItemStackData>(stacks);
        Collections.sort(out, ORDER);
        return out;
    }
}
