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

        public final ItemId item;
        public final int meta;

        ResolvedItem(ItemId item, int meta) {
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

    public static String formatItem(ItemId item, int meta) {
        if (item == null) return "";
        return item.externalId(meta);
    }

    public static String formatItem(String externalItem, int meta) {
        if (externalItem == null) return "";
        return ItemId.fromExternal(externalItem)
            .externalId(meta);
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

    public ItemQuery.Compiled compile(ItemQueryText query) {
        return new ItemQuery.Compiled(query, names, ores);
    }

    public ItemQuery.Compiled compile(String externalQuery) {
        return new ItemQuery.Compiled(ItemQueryText.of(externalQuery), names, ores);
    }

    public boolean matches(ItemStackData stack, ItemQueryText query) {
        return compile(query).matches(stack);
    }

    public boolean matches(ItemStackData stack, String query) {
        return compile(query).matches(stack);
    }

    public boolean matchesOre(ItemStackData stack, ItemQueryText query) {
        return compile(query).matchesOre(stack);
    }

    public boolean matchesOre(ItemStackData stack, String query) {
        return compile(query).matchesOre(stack);
    }

    public List<ItemNameIndex.Match> search(ItemQueryText query) {
        return names.search(query);
    }

    public List<ItemNameIndex.Match> search(String query) {
        return names.search(query);
    }

    public List<ItemNameIndex.Match> bestMatches(ItemQueryText query, Integer metaFilter) {
        return names.bestMatches(query, metaFilter);
    }

    public List<ItemNameIndex.Match> bestMatches(String query, Integer metaFilter) {
        return names.bestMatches(query, metaFilter);
    }

    public String displayZh(ItemId item, int meta, boolean hasNbt) {
        return names.displayZhFor(item, meta, hasNbt);
    }

    public String displayZh(String externalItem, int meta, boolean hasNbt) {
        return names.displayZhFor(externalItem, meta, hasNbt);
    }

    public String displayName(ItemId item, int meta) {
        return registry.displayName(item, meta);
    }

    public String displayName(String externalItem, int meta) {
        return registry.displayName(ItemId.fromExternal(externalItem), meta);
    }

    public ItemId canonicalItemId(ItemQueryText query) {
        return registry.resolveId(query);
    }

    public String canonicalItemName(String query) {
        ItemId id = canonicalItemId(ItemQueryText.of(query));
        return id == null ? null : id.registryName();
    }

    public String canonicalOreName(ItemQueryText query) {
        return ores.canonicalOreName(query == null ? "" : query.expanded());
    }

    public String canonicalOreName(String query) {
        return ores.canonicalOreName(query);
    }

    public List<String> oreNames(ItemId item, int meta) {
        return ores.oreNames(item, meta);
    }

    public List<String> oreNames(String externalItem, int meta) {
        return ores.oreNames(ItemId.fromExternal(externalItem), meta);
    }

    public List<ItemStackData> ores(String oreName) {
        return ores.ores(oreName);
    }

    public List<String> allOreNames() {
        return ores.allOreNames();
    }

    public boolean oreMatches(String oreName, ItemId item, int meta) {
        return ores.matchesOre(oreName, item, meta);
    }

    public boolean oreMatches(String oreName, String externalItem, int meta) {
        return ores.matchesOre(oreName, ItemId.fromExternal(externalItem), meta);
    }

    public String findOreName(List<ItemStackData> members) {
        return ores.findOreName(members);
    }

    public ResolvedItem resolveItem(String externalQuery, boolean metaGiven, int meta, boolean allowRaw) {
        return resolveItem(ItemQueryText.of(externalQuery), metaGiven, meta, allowRaw);
    }

    public ResolvedItem resolveItem(ItemQueryText query, boolean metaGiven, int meta, boolean allowRaw) {
        ResolvedItem direct = resolveRegistryItem(query, metaGiven, meta);
        if (direct != null) return direct;
        Integer metaFilter = metaGiven ? Integer.valueOf(meta) : null;
        List<ItemNameIndex.Match> matches = names.bestMatches(query, metaFilter);
        if (matches.isEmpty()) {
            return allowRaw ? new ResolvedItem(ItemId.of(query.expanded()), metaGiven ? meta : 0) : null;
        }
        Map<String, ItemNameIndex.Entry> distinct = new LinkedHashMap<String, ItemNameIndex.Entry>();
        for (ItemNameIndex.Match match : matches) {
            ItemNameIndex.Entry entry = match.entry;
            String key = entry.item.registryName() + "\u0000" + entry.meta;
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
                "Ambiguous item query '" + query.external() + "' matches " + namesText,
                data);
        }
        ItemNameIndex.Entry chosen = distinct.values()
            .iterator()
            .next();
        if (registry.resolveId(ItemQueryText.of(chosen.item.registryName())) == null) {
            return allowRaw ? new ResolvedItem(ItemId.of(query.expanded()), metaGiven ? meta : 0) : null;
        }
        return new ResolvedItem(chosen.item, metaGiven ? meta : chosen.meta);
    }

    private ResolvedItem resolveRegistryItem(ItemQueryText query, boolean metaGiven, int meta) {
        ItemId canonical = registry.resolveId(query);
        if (canonical != null) return new ResolvedItem(canonical, metaGiven ? meta : 0);
        String expanded = query.expanded();
        int at = expanded.lastIndexOf('@');
        if (at <= 0 || at >= expanded.length() - 1) return null;
        String metaText = expanded.substring(at + 1);
        for (int i = 0; i < metaText.length(); i++) {
            char ch = metaText.charAt(i);
            if (ch < '0' || ch > '9') return null;
        }
        int parsedMeta;
        try {
            parsedMeta = Integer.parseInt(metaText);
        } catch (NumberFormatException e) {
            return null;
        }
        ItemId id = registry.resolveId(ItemQueryText.of(expanded.substring(0, at)));
        if (id == null) return null;
        return new ResolvedItem(id, metaGiven ? meta : parsedMeta);
    }

    public ItemStackData resolveKnownItem(String externalQuery, Collection<ItemStackData> knownItems) {
        return resolveKnownItem(ItemQueryText.of(externalQuery), knownItems);
    }

    public ItemStackData resolveKnownItem(ItemQueryText query, Collection<ItemStackData> knownItems) {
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
            throw new RpcException(
                ErrorCodes.NOT_FOUND,
                "No known recipe output matches item query: " + query.external());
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
                "Ambiguous item query '" + query.external() + "' matches " + namesText,
                data);
        }
        return distinct.values()
            .iterator()
            .next()
            .withCount(1);
    }

    private static String stockKey(ItemStackData stack) {
        return stack.item.registryName() + "\u0000" + stack.meta + "\u0000" + stack.nbtDigest;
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
