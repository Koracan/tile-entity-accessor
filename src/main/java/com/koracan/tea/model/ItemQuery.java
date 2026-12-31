package com.koracan.tea.model;

import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

public final class ItemQuery {

    private static final Logger LOG = LogManager.getLogger("tea");

    private ItemQuery() {}

    public static final class Compiled {

        private final String raw;
        private final ItemQueryText text;
        private final boolean matchAll;
        private final String lowerQuery;
        private final String normalizedQuery;
        private final ItemNameIndex nameIndex;
        private final String canonicalOre;
        private final String exactAtItem;
        private final int exactAtMeta;
        private final boolean hasExactAt;
        private final java.util.Set<ItemId> oreMemberItems;
        private final java.util.Set<ItemId> oreAnyMetaItems;
        private final Map<ItemId, int[]> oreExactMetas;
        private final List<ItemStackData> oreMembers;

        Compiled(String externalQuery, ItemNameIndex nameIndex, OreDictionaryLookup oreLookup) {
            this(ItemQueryText.of(externalQuery), nameIndex, oreLookup);
        }

        Compiled(ItemQueryText query, ItemNameIndex nameIndex, OreDictionaryLookup oreLookup) {
            this.text = query == null ? ItemQueryText.empty() : query;
            this.raw = this.text.external();
            String expanded = this.text.expanded();
            this.matchAll = expanded.isEmpty();
            this.lowerQuery = expanded.toLowerCase(Locale.ROOT);
            this.nameIndex = nameIndex;
            this.normalizedQuery = ItemNameIndex.normalize(expanded);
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
                    } catch (NumberFormatException e) {
                        LOG.debug("Invalid meta selector '" + metaText + "' in item query " + raw, e);
                        parsedAt = false;
                    }
                }
            }
            this.hasExactAt = parsedAt;
            this.exactAtItem = atItem;
            this.exactAtMeta = atMeta;

            OreDictionaryLookup lookup = oreLookup == null ? OreDictionaryLookup.NONE : oreLookup;
            String canonical = matchAll ? null : lookup.canonicalOreName(expanded);
            this.canonicalOre = canonical;
            if (canonical == null) {
                this.oreMemberItems = Collections.emptySet();
                this.oreAnyMetaItems = Collections.emptySet();
                this.oreExactMetas = Collections.emptyMap();
                this.oreMembers = Collections.emptyList();
            } else {
                List<ItemStackData> members = lookup.ores(canonical);
                this.oreMembers = members == null ? Collections.<ItemStackData>emptyList() : members;
                java.util.Set<ItemId> allItems = new java.util.HashSet<ItemId>();
                java.util.Set<ItemId> anyMeta = new java.util.HashSet<ItemId>();
                Map<ItemId, List<Integer>> metasByItem = new HashMap<ItemId, List<Integer>>();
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
                Map<ItemId, int[]> exact = new HashMap<ItemId, int[]>(metasByItem.size());
                for (Map.Entry<ItemId, List<Integer>> entry : metasByItem.entrySet()) {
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

        public String rawQuery() {
            return raw;
        }

        public String lowerQuery() {
            return lowerQuery;
        }

        public String itemNameQuery() {
            return hasExactAt ? exactAtItem : lowerQuery;
        }

        public boolean hasExactMeta() {
            return hasExactAt;
        }

        public String canonicalOre() {
            return canonicalOre;
        }

        public List<ItemStackData> oreMembers() {
            return oreMembers;
        }

        public List<ItemNameIndex.Entry> matchingChineseDisplayEntries() {
            if (nameIndex == null || normalizedQuery.isEmpty()) return Collections.emptyList();
            return nameIndex.matchingDisplayEntries(text);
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
            if (stack.item.registryName()
                .equalsIgnoreCase(text.expanded())) return true;
            return matchesItemAtMeta(stack);
        }

        private boolean matchesItemAtMeta(ItemStackData stack) {
            if (!hasExactAt || stack.meta != exactAtMeta) return false;
            String registryName = stack.item.registryName();
            if (registryName.indexOf('@') >= 0) {
                return (registryName + "@" + stack.meta).toLowerCase(Locale.ROOT)
                    .equals(lowerQuery);
            }
            return registryName.equalsIgnoreCase(exactAtItem);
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
            ItemId item = stack.item;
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

        public boolean registryNameContains(ItemId item) {
            return item != null && !item.isEmpty() && containsIgnoreCase(item.registryName(), lowerQuery);
        }

        public boolean registryMetaContains(ItemId item, int meta) {
            if (item == null || item.isEmpty()) return false;
            return containsIgnoreCase(item.registryName() + "@" + meta, lowerQuery);
        }

        public boolean displayContains(ItemStackData stack) {
            if (stack == null || stack.display.isEmpty()) return false;
            return containsIgnoreCase(stack.display, lowerQuery);
        }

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
