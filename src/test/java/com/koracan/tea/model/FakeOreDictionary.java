package com.koracan.tea.model;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;

/** In-memory ore dictionary lookup for unit tests. */
public final class FakeOreDictionary implements OreDictionaryLookup {

    private final Map<String, List<ItemStackData>> ores = new LinkedHashMap<String, List<ItemStackData>>();

    public FakeOreDictionary register(String oreName, String item, int meta) {
        return register(oreName, new ItemStackData(item, meta, 1, "", null, ""));
    }

    public FakeOreDictionary register(String oreName, ItemStackData... members) {
        List<ItemStackData> list = ores.get(oreName);
        if (list == null) {
            list = new ArrayList<ItemStackData>();
            ores.put(oreName, list);
        }
        for (ItemStackData member : members) {
            if (member == null) continue;
            boolean found = false;
            for (ItemStackData existing : list) {
                if (existing.item.equals(member.item) && existing.meta == member.meta) {
                    found = true;
                    break;
                }
            }
            if (!found) list.add(member.withCount(1));
        }
        return this;
    }

    @Override
    public List<String> oreNames(String item, int meta) {
        if (item == null || item.isEmpty()) return Collections.emptyList();
        TreeSet<String> names = new TreeSet<String>();
        for (Map.Entry<String, List<ItemStackData>> entry : ores.entrySet()) {
            for (ItemStackData member : entry.getValue()) {
                if (!item.equals(member.item.registryName())) continue;
                if (meta < 0 || member.meta < 0 || member.meta == meta) {
                    names.add(entry.getKey());
                    break;
                }
            }
        }
        return new ArrayList<String>(names);
    }

    @Override
    public List<ItemStackData> ores(String oreName) {
        if (oreName == null) return Collections.emptyList();
        List<ItemStackData> list = ores.get(oreName);
        if (list != null) return Collections.unmodifiableList(new ArrayList<ItemStackData>(list));
        for (Map.Entry<String, List<ItemStackData>> entry : ores.entrySet()) {
            if (entry.getKey()
                .equalsIgnoreCase(oreName)) {
                return Collections.unmodifiableList(new ArrayList<ItemStackData>(entry.getValue()));
            }
        }
        return Collections.emptyList();
    }

    @Override
    public List<String> allOreNames() {
        return new ArrayList<String>(ores.keySet());
    }
}
