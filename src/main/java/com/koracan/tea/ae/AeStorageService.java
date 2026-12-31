package com.koracan.tea.ae;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import com.koracan.tea.model.ItemLookup;
import com.koracan.tea.model.ItemQuery;

public final class AeStorageService {

    public static final int DEFAULT_LIMIT = 100;
    public static final int MAX_LIMIT = 1000;

    private final AeStorageReadAccess access;
    private final ItemLookup lookup;

    public AeStorageService(AeStorageReadAccess access, ItemLookup lookup) {
        if (access == null) throw new IllegalArgumentException("access must not be null");
        this.access = access;
        this.lookup = lookup == null ? ItemLookup.empty() : lookup;
    }

    public StorageListResponse list(StorageListRequest request) {
        AeStorageSnapshot snapshot = access.snapshot(request.handle);
        Normalized normalized = normalize(snapshot);
        ItemQuery.Compiled compiledQuery = lookup.compile(request.query);
        List<AeStoredResource> matching = new ArrayList<AeStoredResource>();
        for (AeStoredResource entry : normalized.items) {
            if (entry.count <= 0) continue;
            if (!"all".equals(request.channel) && !"item".equals(request.channel)) continue;
            if (!entry.matchesQueryCompiled(compiledQuery)) continue;
            matching.add(entry);
        }
        for (AeStoredResource entry : normalized.fluids) {
            if (entry.count <= 0) continue;
            if (!"all".equals(request.channel) && !"fluid".equals(request.channel)) continue;
            if (!entry.matchesQueryCompiled(compiledQuery)) continue;
            matching.add(entry);
        }
        Collections.sort(matching, comparatorFor(request.sort));

        int matched = matching.size();
        int start = Math.min(request.offset, matched);
        int end = (int) Math.min((long) matched, (long) start + (long) request.limit);
        List<AeStoredResource> page = new ArrayList<AeStoredResource>();
        for (int i = start; i < end; i++) {
            AeStoredResource entry = matching.get(i);
            if (entry != null) page.add(entry);
        }
        Integer nextOffset = end < matched ? Integer.valueOf(end) : null;
        return new StorageListResponse(
            page,
            matched,
            countStored(normalized.items),
            countStored(normalized.fluids),
            nextOffset,
            request.includeNbt);
    }

    public StorageGetResponse get(StorageGetRequest request) {
        AeStorageSnapshot snapshot = access.snapshot(request.handle);
        Normalized normalized = normalize(snapshot);
        String desiredKey = request.resource.key();
        AeStoredResource found;
        if (request.resource.isItem()) {
            found = normalized.itemByKey.get(desiredKey);
        } else {
            found = normalized.fluidByKey.get(desiredKey);
        }
        if (found == null) return new StorageGetResponse(0L, false);
        return new StorageGetResponse(found.count, found.craftable);
    }

    private static final class Normalized {

        final List<AeStoredResource> items;
        final List<AeStoredResource> fluids;
        final Map<String, AeStoredResource> itemByKey;
        final Map<String, AeStoredResource> fluidByKey;

        Normalized(List<AeStoredResource> items, List<AeStoredResource> fluids, Map<String, AeStoredResource> itemByKey,
            Map<String, AeStoredResource> fluidByKey) {
            this.items = items;
            this.fluids = fluids;
            this.itemByKey = itemByKey;
            this.fluidByKey = fluidByKey;
        }
    }

    private static Normalized normalize(AeStorageSnapshot snapshot) {
        Map<String, AeStoredResource> items = new LinkedHashMap<String, AeStoredResource>();
        Map<String, AeStoredResource> fluids = new LinkedHashMap<String, AeStoredResource>();
        if (snapshot != null) {
            mergeAll(items, fluids, snapshot.items);
            mergeAll(items, fluids, snapshot.fluids);
        }
        return new Normalized(
            new ArrayList<AeStoredResource>(items.values()),
            new ArrayList<AeStoredResource>(fluids.values()),
            items,
            fluids);
    }

    private static void mergeAll(Map<String, AeStoredResource> items, Map<String, AeStoredResource> fluids,
        List<AeStoredResource> source) {
        if (source == null) return;
        for (AeStoredResource entry : source) {
            if (entry == null) continue;
            Map<String, AeStoredResource> map;
            if (entry.isItem()) {
                map = items;
            } else if (entry.isFluid()) {
                map = fluids;
            } else {
                continue;
            }
            String key = entry.key();
            AeStoredResource existing = map.get(key);
            if (existing == null) {
                map.put(key, entry);
            } else if (existing.isItem() == entry.isItem()) {
                map.put(key, existing.mergedWith(entry));
            }
        }
    }

    private static int countStored(List<AeStoredResource> entries) {
        int count = 0;
        for (AeStoredResource entry : entries) {
            if (entry != null && entry.count > 0) count++;
        }
        return count;
    }

    private static Comparator<AeStoredResource> comparatorFor(String sort) {
        if ("count".equals(sort)) return new Comparator<AeStoredResource>() {

            @Override
            public int compare(AeStoredResource a, AeStoredResource b) {
                int cmp = Long.compare(a.count, b.count);
                return cmp != 0 ? cmp : compareByName(a, b);
            }
        };
        if ("countDesc".equals(sort)) return new Comparator<AeStoredResource>() {

            @Override
            public int compare(AeStoredResource a, AeStoredResource b) {
                int cmp = Long.compare(b.count, a.count);
                return cmp != 0 ? cmp : compareByName(a, b);
            }
        };
        return new Comparator<AeStoredResource>() {

            @Override
            public int compare(AeStoredResource a, AeStoredResource b) {
                return compareByName(a, b);
            }
        };
    }

    private static int compareByName(AeStoredResource a, AeStoredResource b) {
        if (a.isItem() != b.isItem()) return a.isItem() ? -1 : 1;
        if (a.isItem()) {
            int cmp = a.item.item.compareTo(b.item.item);
            if (cmp != 0) return cmp;
            cmp = Integer.compare(a.item.meta, b.item.meta);
            if (cmp != 0) return cmp;
            cmp = a.item.nbtDigest.compareTo(b.item.nbtDigest);
            if (cmp != 0) return cmp;
            return a.item.display.compareTo(b.item.display);
        }
        int cmp = a.fluid.fluid.compareTo(b.fluid.fluid);
        if (cmp != 0) return cmp;
        return a.fluid.display.compareTo(b.fluid.display);
    }
}
