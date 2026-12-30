package com.koracan.tea.model;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;

/**
 * Optional lookup into the live Forge OreDictionary. The pure-data model uses it for ore dictionary matching,
 * recipe ingredient display/planning and item queries without depending on Minecraft classes directly.
 */
public interface OreDictionaryLookup {

    final class Holder {

        static volatile OreDictionaryLookup current = NONE;
    }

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

    static OreDictionaryLookup current() {
        return Holder.current;
    }

    static void install(OreDictionaryLookup lookup) {
        Holder.current = lookup == null ? NONE : lookup;
    }

    /** Sorted unique ore dictionary names the exact item/meta belongs to; meta {@code -1} means any meta. */
    List<String> oreNames(String item, int meta);

    /** Member prototypes (count 1) of an ore dictionary in registration order; wildcard meta is normalised to -1. */
    List<ItemStackData> ores(String oreName);

    /** All currently registered ore dictionary names. */
    List<String> allOreNames();

    /** Canonical ore dictionary name for a case-insensitive query, or null when no such ore exists. */
    default String canonicalOreName(String query) {
        if (query == null || query.isEmpty()) return null;
        List<String> all = allOreNames();
        if (all == null) return null;
        for (String name : all) {
            if (name != null && name.equalsIgnoreCase(query)) return name;
        }
        return null;
    }

    /** True when the item/meta belongs to {@code oreName}; meta {@code -1} matches members of any meta. */
    default boolean matchesOre(String oreName, String item, int meta) {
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

    /**
     * Finds the unique ore dictionary name whose member list is exactly {@code members}, or null. Returns the
     * lexicographically first candidate when several ore names share the same member list.
     */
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
