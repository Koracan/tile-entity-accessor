package com.koracan.tea.model;

import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** String based item filter used by search and transfer. */
public final class ItemQuery {

    private ItemQuery() {}

    /**
     * Matches when query equals the registry name (case-insensitive), equals or is contained in the display name
     * (case-insensitive), or equals "registry@meta". Also matches localized display names and ore dictionary names.
     */
    public static boolean matches(ItemStackData stack, String query) {
        return compile(query).matches(stack);
    }

    /** Compiles a query once so batch scans do not repeat normalization, aliasing and ore lookups per item. */
    public static Compiled compile(String query) {
        return new Compiled(query);
    }

    /** True when the query names an existing ore dictionary and the stack belongs to it. */
    public static boolean matchesOre(ItemStackData stack, String query) {
        return compile(query).matchesOre(stack);
    }

    /** Precomputed query state; reusable across many stacks for one RPC call. */
    public static final class Compiled {

        private final String raw;
        private final boolean matchAll;
        private final String expanded;
        private final String lowerQuery;
        private final String normalizedQuery;
        private final ItemNameIndex nameIndex;
        private final String canonicalOre;
        private final String exactAtItem;
        private final int exactAtMeta;
        private final boolean hasExactAt;
        private final java.util.Set<String> oreMemberItems;
        private final java.util.Set<String> oreAnyMetaItems;
        private final Map<String, int[]> oreExactMetas;
        private final List<ItemStackData> oreMembers;

        private Compiled(String query) {
            this.raw = query == null ? "" : query;
            this.matchAll = raw.isEmpty();
            this.expanded = matchAll ? "" : ItemAliases.expandQuery(raw);
            this.lowerQuery = expanded.toLowerCase(Locale.ROOT);
            this.nameIndex = ItemNameIndex.current();
            this.normalizedQuery = ItemNameIndex.normalize(raw);
            String atItem = null;
            int atMeta = 0;
            boolean parsedAt = false;
            int at = lowerQuery.lastIndexOf('@');
            if (at > 0 && at < lowerQuery.length() - 1) {
                String metaText = lowerQuery.substring(at + 1);
                boolean valid = true;
                int start = 0;
                if (metaText.charAt(0) == '-') {
                    start = 1;
                }
                if (start >= metaText.length()) valid = false;
                for (int i = start; valid && i < metaText.length(); i++) {
                    char ch = metaText.charAt(i);
                    if (ch < '0' || ch > '9') valid = false;
                }
                if (valid) {
                    try {
                        atMeta = Integer.parseInt(metaText);
                        atItem = lowerQuery.substring(0, at);
                        parsedAt = true;
                    } catch (NumberFormatException ignored) {
                        parsedAt = false;
                    }
                }
            }
            this.hasExactAt = parsedAt;
            this.exactAtItem = atItem;
            this.exactAtMeta = atMeta;

            OreDictionaryLookup lookup = OreDictionaryLookup.current();
            String canonical = matchAll ? null : lookup.canonicalOreName(raw);
            this.canonicalOre = canonical;
            if (canonical == null) {
                this.oreMemberItems = Collections.emptySet();
                this.oreAnyMetaItems = Collections.emptySet();
                this.oreExactMetas = Collections.emptyMap();
                this.oreMembers = Collections.emptyList();
            } else {
                List<ItemStackData> members = lookup.ores(canonical);
                this.oreMembers = members == null ? Collections.<ItemStackData>emptyList() : members;
                java.util.Set<String> allItems = new java.util.HashSet<String>();
                java.util.Set<String> anyMeta = new java.util.HashSet<String>();
                Map<String, List<Integer>> metasByItem = new HashMap<String, List<Integer>>();
                for (ItemStackData member : oreMembers) {
                    if (member == null || member.item == null || member.item.isEmpty()) continue;
                    allItems.add(member.item);
                    if (member.meta < 0) {
                        anyMeta.add(member.item);
                    } else {
                        List<Integer> metas = metasByItem.get(member.item);
                        if (metas == null) {
                            metas = new java.util.ArrayList<Integer>();
                            metasByItem.put(member.item, metas);
                        }
                        if (!metas.contains(Integer.valueOf(member.meta))) metas.add(Integer.valueOf(member.meta));
                    }
                }
                Map<String, int[]> exact = new HashMap<String, int[]>(metasByItem.size());
                for (Map.Entry<String, List<Integer>> entry : metasByItem.entrySet()) {
                    List<Integer> metas = entry.getValue();
                    int[] values = new int[metas.size()];
                    for (int i = 0; i < values.length; i++) values[i] = metas.get(i)
                        .intValue();
                    exact.put(entry.getKey(), values);
                }
                this.oreMemberItems = allItems;
                this.oreAnyMetaItems = anyMeta;
                this.oreExactMetas = exact;
            }
        }

        public boolean isMatchAll() {
            return matchAll;
        }

        public String expandedQuery() {
            return expanded;
        }

        public String rawQuery() {
            return raw;
        }

        public String lowerQuery() {
            return lowerQuery;
        }

        /** Registry-name part of the query when it is an item id or item@meta, else the lowercased query. */
        public String itemNameQuery() {
            return hasExactAt ? exactAtItem : lowerQuery;
        }

        /** True when the query includes an explicit {@code item@meta} suffix. */
        public boolean hasExactMeta() {
            return hasExactAt;
        }

        public String canonicalOre() {
            return canonicalOre;
        }

        public List<ItemStackData> oreMembers() {
            return oreMembers;
        }

        /** Chinese display rows whose normalized display contains the normalized raw query. */
        public List<ItemNameIndex.Entry> matchingChineseDisplayEntries() {
            if (nameIndex == null || normalizedQuery.isEmpty()) return Collections.emptyList();
            return nameIndex.matchingDisplayEntries(raw);
        }

        public boolean matches(ItemStackData stack) {
            if (matchAll) return true;
            if (stack == null) return false;
            if (matchesExactRegistry(stack)) return true;
            if (!stack.display.isEmpty() && containsIgnoreCase(stack.display, lowerQuery)) return true;
            if (nameIndex != null && nameIndex.matchesDisplayNormalized(stack.item, stack.meta, normalizedQuery))
                return true;
            return matchesOre(stack);
        }

        public boolean matchesExactRegistry(ItemStackData stack) {
            if (matchAll || stack == null) return false;
            if (stack.item.equalsIgnoreCase(expanded)) return true;
            return matchesItemAtMeta(stack);
        }

        private boolean matchesItemAtMeta(ItemStackData stack) {
            if (!hasExactAt || stack.meta != exactAtMeta) return false;
            if (stack.item.indexOf('@') >= 0) {
                return (stack.item + "@" + stack.meta).toLowerCase(Locale.ROOT)
                    .equals(lowerQuery);
            }
            return stack.item.equalsIgnoreCase(exactAtItem);
        }

        public boolean matchesExactDisplayName(ItemStackData stack) {
            if (matchAll || stack == null || stack.display.isEmpty()) return false;
            return stack.display.length() == lowerQuery.length()
                && stack.display.regionMatches(true, 0, lowerQuery, 0, lowerQuery.length());
        }

        public boolean matchesExactChineseDisplay(ItemStackData stack) {
            if (matchAll || stack == null || nameIndex == null) return false;
            return nameIndex.matchesExactDisplayNormalized(stack.item, stack.meta, normalizedQuery);
        }

        public boolean matchesChineseDisplay(ItemStackData stack) {
            if (matchAll || stack == null || nameIndex == null) return false;
            return nameIndex.matchesDisplayNormalized(stack.item, stack.meta, normalizedQuery);
        }

        public boolean matchesOre(ItemStackData stack) {
            if (matchAll || canonicalOre == null || stack == null) return false;
            String item = stack.item;
            if (item == null || item.isEmpty()) return false;
            if (stack.meta < 0) return oreMemberItems.contains(item);
            if (oreAnyMetaItems.contains(item)) return true;
            int[] metas = oreExactMetas.get(item);
            if (metas == null) return false;
            for (int meta : metas) {
                if (meta == stack.meta) return true;
            }
            return false;
        }

        /** Pattern-style check: registry name or registry@meta contains the lowercased expanded query. */
        public boolean registryNameContains(String item) {
            return item != null && !item.isEmpty() && containsIgnoreCase(item, lowerQuery);
        }

        public boolean registryMetaContains(String item, int meta) {
            if (item == null || item.isEmpty()) return false;
            return containsIgnoreCase(item + "@" + meta, lowerQuery);
        }

        public boolean displayContains(ItemStackData stack) {
            if (stack == null || stack.display.isEmpty()) return false;
            return containsIgnoreCase(stack.display, lowerQuery);
        }

        /** True when the lowercased expanded query is contained in the text, ignoring case. */
        public boolean textContains(String text) {
            return text != null && !text.isEmpty() && containsIgnoreCase(text, lowerQuery);
        }

        private static boolean containsIgnoreCase(String text, String lowerNeedle) {
            int m = lowerNeedle.length();
            if (m == 0) return true;
            int n = text.length();
            if (m > n) return false;
            int limit = n - m;
            for (int i = 0; i <= limit; i++) {
                if (text.regionMatches(true, i, lowerNeedle, 0, m)) return true;
            }
            return false;
        }
    }
}
