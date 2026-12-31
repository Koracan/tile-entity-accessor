package com.koracan.tea.craft;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;

import com.koracan.tea.model.ItemLookup;
import com.koracan.tea.model.ItemStackData;

/** Multiset of item stacks keyed by full item identity (item, meta, NBT digest), ignoring stack counts. */
public final class StockSnapshot {

    private static final class Entry {

        final ItemStackData prototype;
        int count;

        Entry(ItemStackData prototype, int count) {
            this.prototype = prototype;
            this.count = count;
        }
    }

    private final LinkedHashMap<String, Entry> entries = new LinkedHashMap<String, Entry>();

    public StockSnapshot() {}

    public StockSnapshot(Collection<ItemStackData> stacks) {
        if (stacks != null) {
            for (ItemStackData stack : stacks) add(stack);
        }
    }

    public static StockSnapshot of(ItemStackData... stacks) {
        StockSnapshot snapshot = new StockSnapshot();
        if (stacks != null) {
            for (ItemStackData stack : stacks) snapshot.add(stack);
        }
        return snapshot;
    }

    /** Full identity key used by the snapshot (item, meta and NBT digest). */
    public static String keyOf(ItemStackData stack) {
        return stack.item + "\u0000" + stack.meta + "\u0000" + stack.nbtDigest;
    }

    public StockSnapshot copy() {
        StockSnapshot copy = new StockSnapshot();
        for (Entry e : entries.values()) {
            copy.entries.put(keyOf(e.prototype), new Entry(e.prototype, e.count));
        }
        return copy;
    }

    public void add(ItemStackData stack) {
        if (stack == null || stack.count <= 0) return;
        String key = keyOf(stack);
        Entry entry = entries.get(key);
        if (entry == null) {
            entries.put(key, new Entry(stack.withCount(1), stack.count));
        } else {
            entry.count += stack.count;
        }
    }

    public void addAll(Collection<ItemStackData> stacks) {
        if (stacks != null) {
            for (ItemStackData s : stacks) add(s);
        }
    }

    /** Total count of items matching the pattern. */
    public int count(ItemPattern pattern, ItemLookup lookup) {
        if (pattern == null) return 0;
        int total = 0;
        for (Entry e : entries.values()) {
            if (pattern.matches(e.prototype, lookup)) total += e.count;
        }
        return total;
    }

    /** Count of items with the exact same identity (including NBT digest). */
    public int countExact(ItemStackData prototype) {
        if (prototype == null) return 0;
        Entry e = entries.get(keyOf(prototype));
        return e == null ? 0 : e.count;
    }

    /** Simulates consuming up to {@code amount} items matching the pattern; returns how many were taken. */
    public int take(ItemPattern pattern, int amount, ItemLookup lookup) {
        return sum(takeDetailed(pattern, amount, lookup));
    }

    /**
     * Consumes up to {@code amount} items matching the pattern in insertion order and returns the concrete stacks
     * taken (counts are the taken amounts).
     */
    public List<ItemStackData> takeDetailed(ItemPattern pattern, int amount, ItemLookup lookup) {
        if (pattern == null || amount <= 0) return Collections.emptyList();
        List<ItemStackData> taken = new ArrayList<ItemStackData>();
        int remaining = amount;
        Iterator<java.util.Map.Entry<String, Entry>> it = entries.entrySet()
            .iterator();
        while (it.hasNext() && remaining > 0) {
            Entry e = it.next()
                .getValue();
            if (!pattern.matches(e.prototype, lookup)) continue;
            int take = Math.min(remaining, e.count);
            taken.add(e.prototype.withCount(take));
            e.count -= take;
            remaining -= take;
            if (e.count <= 0) it.remove();
        }
        return taken;
    }

    /** Consumes up to {@code amount} items with the exact identity and returns the concrete stacks taken. */
    public List<ItemStackData> takeExactDetailed(ItemStackData prototype, int amount) {
        if (prototype == null || amount <= 0) return Collections.emptyList();
        String key = keyOf(prototype);
        Entry e = entries.get(key);
        if (e == null) return Collections.emptyList();
        int take = Math.min(amount, e.count);
        if (take <= 0) return Collections.emptyList();
        e.count -= take;
        if (e.count <= 0) entries.remove(key);
        return Collections.singletonList(e.prototype.withCount(take));
    }

    public int takeExact(ItemStackData prototype, int amount) {
        return sum(takeExactDetailed(prototype, amount));
    }

    /** Entries in insertion order with their current counts. */
    public List<ItemStackData> entries() {
        List<ItemStackData> out = new ArrayList<ItemStackData>(entries.size());
        for (Entry e : entries.values()) out.add(e.prototype.withCount(e.count));
        return out;
    }

    public boolean isEmpty() {
        return entries.isEmpty();
    }

    public int totalCount() {
        int total = 0;
        for (Entry e : entries.values()) total += e.count;
        return total;
    }

    public static int sum(Collection<ItemStackData> stacks) {
        int total = 0;
        if (stacks != null) {
            for (ItemStackData s : stacks) total += s.count;
        }
        return total;
    }

    @Override
    public String toString() {
        return entries().toString();
    }
}
