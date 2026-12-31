package com.koracan.tea.ae.patterns;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.koracan.tea.ae.AeStoredResource;
import com.koracan.tea.model.ItemLookup;
import com.koracan.tea.model.ItemQuery;

/** Decoded, condensed view of one encoded pattern stored in a provider slot. */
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

    /** Invalid placeholder view used only when a provider slot is occupied but no view could be built. */
    public static PatternViewData invalid() {
        return new PatternViewData("processing", null, null, false, false, false);
    }

    /** Condenses duplicate resources by identity and sums their counts, preserving first-seen order. */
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

    /** True when query is empty or matches any input or output resource (name or display contains, ignoring case). */
    public boolean matchesQuery(String query, ItemLookup lookup) {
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

    public JsonObject toJson(ItemLookup lookup) {
        return toJson(null, null, lookup);
    }

    /** Builds the pattern view JSON, optionally prefixed with provider node and slot. */
    public JsonObject toJson(String provider, Integer slot, ItemLookup lookup) {
        JsonObject o = new JsonObject();
        if (provider != null) o.addProperty("provider", provider);
        if (slot != null) o.addProperty("slot", slot.intValue());
        addFields(o, lookup);
        return o;
    }

    public void addFields(JsonObject o, ItemLookup lookup) {
        o.addProperty("type", type);
        o.add("inputs", resourcesJson(inputs, lookup));
        o.add("outputs", resourcesJson(outputs, lookup));
        o.addProperty("substitutes", substitutes);
        o.addProperty("beSubstitute", beSubstitute);
        o.addProperty("valid", valid);
    }

    private static JsonArray resourcesJson(List<AeStoredResource> resources, ItemLookup lookup) {
        JsonArray array = new JsonArray();
        if (resources != null) {
            for (AeStoredResource resource : resources) {
                if (resource == null) continue;
                JsonObject json = resource.toJson(false, lookup);
                if (json != null) array.add(json);
            }
        }
        return array;
    }
}
