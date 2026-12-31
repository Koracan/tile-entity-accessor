package com.koracan.tea.model;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import com.google.gson.JsonArray;
import com.koracan.tea.rpc.RpcException;

public final class ItemLookup {

    public static final class ResolvedItem {

        public final String item;
        public final int meta;

        ResolvedItem(String item, int meta) {
            this.item = item;
            this.meta = meta;
        }
    }

    private final ItemNameIndex names;
    private final OreDictionaryLookup ores;
    private final ItemRegistryLookup registry;

    public ItemLookup(ItemNameIndex names, OreDictionaryLookup ores, ItemRegistryLookup registry) {
        this.names = names == null ? ItemNameIndex.empty() : names;
        this.ores = ores == null ? OreDictionaryLookup.NONE : ores;
        this.registry = registry == null ? ItemRegistryLookup.NONE : registry;
    }

    public static ItemLookup empty() {
        return new ItemLookup(ItemNameIndex.empty(), OreDictionaryLookup.NONE, ItemRegistryLookup.NONE);
    }

    public static String formatItem(String item, int meta) {
        if (item == null) return "";
        return meta == 0 ? item : item + "@" + meta;
    }

    public ItemNameIndex nameIndex() {
        return names;
    }

    public OreDictionaryLookup oreDictionary() {
        return ores;
    }

    public ItemRegistryLookup registry() {
        return registry;
    }

    public boolean indexLoaded() {
        return names.isLoaded();
    }

    public ItemQuery.Compiled compile(String query) {
        return new ItemQuery.Compiled(query, names, ores);
    }

    public boolean matches(ItemStackData stack, String query) {
        return compile(query).matches(stack);
    }

    public boolean matchesOre(ItemStackData stack, String query) {
        return compile(query).matchesOre(stack);
    }

    public List<ItemNameIndex.Match> search(String query) {
        return names.search(query);
    }

    public List<ItemNameIndex.Match> bestMatches(String query, Integer metaFilter) {
        return names.bestMatches(query, metaFilter);
    }

    public String displayZh(String item, int meta, boolean hasNbt) {
        return names.displayZhFor(item, meta, hasNbt);
    }

    public String displayName(String item, int meta) {
        return registry.displayName(item, meta);
    }

    public String canonicalItemName(String item) {
        return registry.canonicalName(item);
    }

    public String canonicalOreName(String query) {
        return ores.canonicalOreName(query);
    }

    public List<String> oreNames(String item, int meta) {
        return ores.oreNames(item, meta);
    }

    public List<ItemStackData> ores(String oreName) {
        return ores.ores(oreName);
    }

    public List<String> allOreNames() {
        return ores.allOreNames();
    }

    public boolean oreMatches(String oreName, String item, int meta) {
        return ores.matchesOre(oreName, item, meta);
    }

    public String findOreName(List<ItemStackData> members) {
        return ores.findOreName(members);
    }

    public ResolvedItem resolveItem(String query, boolean metaGiven, int meta, boolean allowRaw) {
        String canonical = registry.canonicalName(query);
        if (canonical != null) return new ResolvedItem(canonical, metaGiven ? meta : 0);
        Integer metaFilter = metaGiven ? Integer.valueOf(meta) : null;
        List<ItemNameIndex.Match> matches = names.bestMatches(query, metaFilter);
        if (matches.isEmpty()) {
            return allowRaw ? new ResolvedItem(query, metaGiven ? meta : 0) : null;
        }
        Map<String, ItemNameIndex.Entry> distinct = new LinkedHashMap<String, ItemNameIndex.Entry>();
        for (ItemNameIndex.Match match : matches) {
            ItemNameIndex.Entry entry = match.entry;
            String key = entry.item + "\u0000" + entry.meta;
            if (!distinct.containsKey(key)) distinct.put(key, entry);
        }
        if (distinct.size() > 1) {
            JsonArray data = new JsonArray();
            StringBuilder namesText = new StringBuilder();
            for (ItemNameIndex.Entry entry : distinct.values()) {
                data.add(entry.toJson());
                if (namesText.length() > 0) namesText.append(", ");
                namesText.append(formatItem(entry.item, entry.meta));
                namesText.append(" (")
                    .append(entry.displayZh)
                    .append(")");
            }
            throw new RpcException(
                ErrorCodes.AMBIGUOUS,
                "Ambiguous item query '" + query + "' matches " + namesText,
                data);
        }
        ItemNameIndex.Entry chosen = distinct.values()
            .iterator()
            .next();
        if (registry.canonicalName(chosen.item) == null) {
            return allowRaw ? new ResolvedItem(query, metaGiven ? meta : 0) : null;
        }
        return new ResolvedItem(chosen.item, metaGiven ? meta : chosen.meta);
    }

    public ItemStackData resolveKnownItem(String query, Collection<ItemStackData> knownItems) {
        if (query == null || query.isEmpty()) {
            throw new RpcException(ErrorCodes.NOT_FOUND, "Item query must not be empty");
        }
        ItemQuery.Compiled compiled = compile(query);
        LinkedHashMap<String, ItemStackData> distinct = new LinkedHashMap<String, ItemStackData>();
        int bestTier = 0;
        if (knownItems != null) {
            for (ItemStackData stack : knownItems) {
                if (stack == null) continue;
                if (!compiled.matches(stack)) continue;
                int tier = matchTier(stack, compiled);
                if (tier > bestTier) {
                    bestTier = tier;
                    distinct.clear();
                } else if (tier < bestTier) {
                    continue;
                }
                String key = stockKey(stack);
                if (!distinct.containsKey(key)) distinct.put(key, stack);
            }
        }
        if (distinct.isEmpty()) {
            throw new RpcException(ErrorCodes.NOT_FOUND, "No known recipe output matches item query: " + query);
        }
        if (distinct.size() > 1) {
            JsonArray data = new JsonArray();
            List<String> namesText = new ArrayList<String>();
            for (ItemStackData stack : distinct.values()) {
                data.add(
                    stack.withCount(1)
                        .toJson(false, this));
                namesText.add(formatItem(stack.item, stack.meta));
            }
            throw new RpcException(
                ErrorCodes.AMBIGUOUS,
                "Ambiguous item query '" + query + "' matches " + namesText,
                data);
        }
        return distinct.values()
            .iterator()
            .next()
            .withCount(1);
    }

    private static String stockKey(ItemStackData stack) {
        return stack.item + "\u0000" + stack.meta + "\u0000" + stack.nbtDigest;
    }

    private static int matchTier(ItemStackData stack, ItemQuery.Compiled query) {
        if (query.matchesExactRegistry(stack)) {
            return 3;
        }
        if (query.matchesExactDisplayName(stack)) {
            return 2;
        }
        if (query.matchesExactChineseDisplay(stack)) {
            return 2;
        }
        return 1;
    }
}
