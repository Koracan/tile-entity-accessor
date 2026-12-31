package com.koracan.tea.model;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;

public interface OreDictionaryLookup {

    OreDictionaryLookup NONE = new OreDictionaryLookup() {

        @Override
        public List<String> oreNames(String item, int meta) {
            return Collections.emptyList();
        }

        @Override
        public List<ItemStackData> ores(String oreName) {
            return Collections.emptyList();
        }

        @Override
        public List<String> allOreNames() {
            return Collections.emptyList();
        }
    };

    List<String> oreNames(String item, int meta);

    List<ItemStackData> ores(String oreName);

    List<String> allOreNames();

    default List<String> oreNames(ItemId item, int meta) {
        return item == null || item.isEmpty() ? Collections.<String>emptyList() : oreNames(item.registryName(), meta);
    }

    default String canonicalOreName(String query) {
        if (query == null || query.isEmpty()) return null;
        List<String> all = allOreNames();
        if (all == null) return null;
        for (String name : all) {
            if (name != null && name.equalsIgnoreCase(query)) return name;
        }
        return null;
    }

    default boolean matchesOre(String oreName, String item, int meta) {
        if (oreName == null || oreName.isEmpty() || item == null || item.isEmpty()) return false;
        return matchesOre(oreName, ItemId.of(item), meta);
    }

    default boolean matchesOre(String oreName, ItemId item, int meta) {
        if (oreName == null || oreName.isEmpty() || item == null || item.isEmpty()) return false;
        List<ItemStackData> members = ores(oreName);
        if (members == null) return false;
        for (ItemStackData member : members) {
            if (member == null || member.item == null) continue;
            if (!item.equals(member.item)) continue;
            if (meta < 0 || member.meta < 0 || member.meta == meta) return true;
        }
        return false;
    }

    default String findOreName(List<ItemStackData> members) {
        if (members == null || members.isEmpty()) return null;
        ItemStackData first = null;
        for (ItemStackData member : members) {
            if (member != null && member.item != null && !member.item.isEmpty()) {
                first = member;
                break;
            }
        }
        if (first == null) return null;
        List<String> candidates = new ArrayList<String>();
        List<String> firstNames = oreNames(first.item, first.meta < 0 ? 0 : first.meta);
        if (firstNames != null) candidates.addAll(firstNames);
        Collections.sort(candidates, new Comparator<String>() {

            @Override
            public int compare(String a, String b) {
                String sa = a == null ? "" : a;
                String sb = b == null ? "" : b;
                return sa.compareTo(sb);
            }
        });
        for (String candidate : candidates) {
            if (sameMembers(members, ores(candidate))) return candidate;
        }
        return null;
    }

    static boolean sameMembers(List<ItemStackData> a, List<ItemStackData> b) {
        if (a == null || b == null) return false;
        int i = 0;
        int j = 0;
        while (true) {
            while (i < a.size() && a.get(i) == null) i++;
            while (j < b.size() && b.get(j) == null) j++;
            if (i >= a.size() || j >= b.size()) return i >= a.size() && j >= b.size();
            ItemStackData x = a.get(i++);
            ItemStackData y = b.get(j++);
            if (x.item == null || !x.item.equals(y.item) || x.meta != y.meta) return false;
        }
    }
}
