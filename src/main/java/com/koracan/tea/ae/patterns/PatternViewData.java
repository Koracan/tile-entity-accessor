package com.koracan.tea.ae.patterns;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;

import com.koracan.tea.ae.AeStoredResource;
import com.koracan.tea.model.ItemLookup;
import com.koracan.tea.model.ItemQuery;
import com.koracan.tea.model.ItemQueryText;

public final class PatternViewData {

    public final String type;
    public final List<AeStoredResource> inputs;
    public final List<AeStoredResource> outputs;
    public final boolean substitutes;
    public final boolean beSubstitute;
    public final boolean valid;

    public PatternViewData(String type, List<AeStoredResource> inputs, List<AeStoredResource> outputs,
        boolean substitutes, boolean beSubstitute, boolean valid) {
        this.type = type == null || type.isEmpty() ? "processing" : type;
        this.inputs = condense(inputs);
        this.outputs = condense(outputs);
        this.substitutes = substitutes;
        this.beSubstitute = beSubstitute;
        this.valid = valid;
    }

    public static PatternViewData invalid() {
        return new PatternViewData("processing", null, null, false, false, false);
    }

    public static List<AeStoredResource> condense(List<AeStoredResource> resources) {
        if (resources == null || resources.isEmpty()) return Collections.emptyList();
        LinkedHashMap<String, AeStoredResource> merged = new LinkedHashMap<String, AeStoredResource>();
        for (AeStoredResource resource : resources) {
            if (resource == null) continue;
            if (!resource.isItem() && !resource.isFluid()) continue;
            if (resource.count <= 0) continue;
            String key = (resource.isItem() ? "i:" : "f:") + resource.key();
            AeStoredResource existing = merged.get(key);
            if (existing == null) {
                merged.put(key, resource);
            } else {
                merged.put(key, existing.mergedWith(resource));
            }
        }
        return Collections.unmodifiableList(new ArrayList<AeStoredResource>(merged.values()));
    }

    public boolean matchesQuery(String query, ItemLookup lookup, Object... ignored) {
        if (query == null || query.isEmpty()) return true;
        return matchesQuery(ItemQueryText.of(query), lookup);
    }

    public boolean matchesQuery(ItemQueryText query, ItemLookup lookup) {
        if (query == null || query.isEmpty()) return true;
        return matchesQueryCompiled(lookup.compile(query));
    }

    public boolean matchesQueryCompiled(ItemQuery.Compiled query) {
        if (query == null || query.isMatchAll()) return true;
        for (AeStoredResource resource : inputs) {
            if (matchesResourceQueryCompiled(resource, query)) return true;
        }
        for (AeStoredResource resource : outputs) {
            if (matchesResourceQueryCompiled(resource, query)) return true;
        }
        return false;
    }

    public static boolean matchesResourceQuery(AeStoredResource resource, String query, ItemLookup lookup) {
        if (query == null || query.isEmpty()) return true;
        return matchesResourceQueryCompiled(resource, lookup.compile(query));
    }

    public static boolean matchesResourceQueryCompiled(AeStoredResource resource, ItemQuery.Compiled query) {
        if (query == null || query.isMatchAll()) return true;
        if (resource == null) return false;
        if (resource.isItem() && resource.item != null) {
            if (query.registryNameContains(resource.item.item)) return true;
            if (query.registryMetaContains(resource.item.item, resource.item.meta)) return true;
            if (query.displayContains(resource.item)) return true;
            if (query.matchesChineseDisplay(resource.item)) return true;
            return query.matchesOre(resource.item);
        }
        if (resource.isFluid() && resource.fluid != null) {
            if (query.textContains(resource.fluid.fluid)) return true;
            return query.textContains(resource.fluid.display);
        }
        return false;
    }
}
