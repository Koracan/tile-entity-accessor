package com.koracan.tea.ae;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.koracan.tea.core.JsonParams;
import com.koracan.tea.model.FluidStackData;
import com.koracan.tea.model.ItemLookup;
import com.koracan.tea.model.ItemQuery;
import com.koracan.tea.model.ItemStackData;

/** Pure list/get logic for AE storage, driven through {@link AeStorageReadAccess} so it is testable with fakes. */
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

    public JsonObject list(JsonObject params) {
        JsonObject p = params == null ? new JsonObject() : params;
        String handle = JsonParams.requireNonEmptyString(p, "handle", "handle");
        String channel = JsonParams.optionalString(p, "channel", "channel");
        if (channel == null) channel = "all";
        if (!"item".equals(channel) && !"fluid".equals(channel) && !"all".equals(channel)) {
            throw JsonParams.invalid("parameter 'channel' must be \"item\", \"fluid\" or \"all\"");
        }
        String query = JsonParams.optionalString(p, "query", "query");
        String sort = JsonParams.optionalString(p, "sort", "sort");
        if (sort == null) sort = "name";
        if (!"name".equals(sort) && !"count".equals(sort) && !"countDesc".equals(sort)) {
            throw JsonParams.invalid("parameter 'sort' must be \"name\", \"count\" or \"countDesc\"");
        }
        Integer limitParam = JsonParams.optionalInt(p, "limit", "limit");
        int limit = limitParam == null ? DEFAULT_LIMIT : limitParam.intValue();
        if (limit <= 0) throw JsonParams.invalid("parameter 'limit' must be a positive integer");
        if (limit > MAX_LIMIT) limit = MAX_LIMIT;
        String cursor = JsonParams.optionalString(p, "cursor", "cursor");
        int offset = cursor == null ? 0 : parseCursor(cursor);
        boolean includeNbt = JsonParams.optionalBoolean(p, "nbt", "nbt", false);

        AeStorageSnapshot snapshot = access.snapshot(handle);
        Normalized normalized = normalize(snapshot);
        ItemQuery.Compiled compiledQuery = lookup.compile(query);
        List<AeStoredResource> matching = new ArrayList<AeStoredResource>();
        for (AeStoredResource entry : normalized.items) {
            if (entry.count <= 0) continue;
            if (!"all".equals(channel) && !"item".equals(channel)) continue;
            if (!entry.matchesQueryCompiled(compiledQuery)) continue;
            matching.add(entry);
        }
        for (AeStoredResource entry : normalized.fluids) {
            if (entry.count <= 0) continue;
            if (!"all".equals(channel) && !"fluid".equals(channel)) continue;
            if (!entry.matchesQueryCompiled(compiledQuery)) continue;
            matching.add(entry);
        }
        Collections.sort(matching, comparatorFor(sort));

        int matched = matching.size();
        int start = Math.min(offset, matched);
        int end = (int) Math.min((long) matched, (long) start + (long) limit);
        JsonArray resources = new JsonArray();
        for (int i = start; i < end; i++) {
            JsonObject resourceJson = matching.get(i)
                .toJson(includeNbt, lookup);
            if (resourceJson != null) resources.add(resourceJson);
        }
        JsonObject out = new JsonObject();
        out.add("resources", resources);
        out.addProperty("matched", matched);
        JsonObject totalTypes = new JsonObject();
        totalTypes.addProperty("item", countStored(normalized.items));
        totalTypes.addProperty("fluid", countStored(normalized.fluids));
        out.add("totalTypes", totalTypes);
        if (end < matched) out.addProperty("nextCursor", String.valueOf(end));
        return out;
    }

    public JsonObject get(JsonObject params) {
        JsonObject p = params == null ? new JsonObject() : params;
        String handle = JsonParams.requireNonEmptyString(p, "handle", "handle");
        JsonObject resourceKey = JsonParams.requireObject(p, "resource", "resource");
        JsonObject normalizedKey = AeResourceViews.parseKey(resourceKey, "resource", lookup);
        String kind = normalizedKey.get("kind")
            .getAsString();
        String desiredKey;
        if ("item".equals(kind)) {
            String item = normalizedKey.get("item")
                .getAsString();
            int meta = normalizedKey.has("meta") ? normalizedKey.get("meta")
                .getAsInt() : 0;
            String digest = normalizedKey.has("nbtDigest") ? normalizedKey.get("nbtDigest")
                .getAsString() : "";
            desiredKey = AeResourceViews.key(new ItemStackData(item, meta, 1, "", null, digest));
        } else {
            String fluid = normalizedKey.get("fluid")
                .getAsString();
            desiredKey = AeResourceViews.key(new FluidStackData(fluid, 1));
        }

        AeStorageSnapshot snapshot = access.snapshot(handle);
        Normalized normalized = normalize(snapshot);
        AeStoredResource found = null;
        if ("item".equals(kind)) {
            found = normalized.itemByKey.get(desiredKey);
        } else {
            found = normalized.fluidByKey.get(desiredKey);
        }
        JsonObject out = new JsonObject();
        if (found == null) {
            out.addProperty("stored", 0L);
            out.addProperty("craftable", false);
        } else {
            out.addProperty("stored", found.count);
            out.addProperty("craftable", found.craftable);
        }
        return out;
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
        // Channel order: item before fluid.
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

    private static int parseCursor(String cursor) {
        if (cursor == null || cursor.isEmpty()) {
            throw JsonParams.invalid("parameter 'cursor' must be a non-negative integer");
        }
        for (int i = 0; i < cursor.length(); i++) {
            char ch = cursor.charAt(i);
            if (ch < '0' || ch > '9') {
                throw JsonParams.invalid("parameter 'cursor' must be a non-negative integer");
            }
        }
        try {
            long value = Long.parseLong(cursor);
            if (value > Integer.MAX_VALUE) {
                throw JsonParams.invalid("parameter 'cursor' must be a non-negative integer");
            }
            return (int) value;
        } catch (NumberFormatException ex) {
            throw JsonParams.invalid("parameter 'cursor' must be a non-negative integer");
        }
    }
}
