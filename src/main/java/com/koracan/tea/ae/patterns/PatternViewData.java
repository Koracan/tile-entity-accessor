package com.koracan.tea.ae.patterns;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.koracan.tea.ae.AeStoredResource;
import com.koracan.tea.model.ItemAliases;
import com.koracan.tea.model.ItemNameIndex;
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
    public boolean matchesQuery(String query) {
        if (query == null || query.isEmpty()) return true;
        for (AeStoredResource resource : inputs) {
            if (matchesResourceQuery(resource, query)) return true;
        }
        for (AeStoredResource resource : outputs) {
            if (matchesResourceQuery(resource, query)) return true;
        }
        return false;
    }

    public static boolean matchesResourceQuery(AeStoredResource resource, String query) {
        if (query == null || query.isEmpty()) return true;
        if (resource == null) return false;
        String expanded = ItemAliases.expandQuery(query);
        String q = expanded.toLowerCase(Locale.ROOT);
        if (resource.isItem() && resource.item != null) {
            String name = resource.item.item == null ? "" : resource.item.item.toLowerCase(Locale.ROOT);
            if (name.contains(q)) return true;
            if ((name + "@" + resource.item.meta).contains(q)) return true;
            String display = resource.item.display == null ? "" : resource.item.display.toLowerCase(Locale.ROOT);
            if (!display.isEmpty() && display.contains(q)) return true;
            if (ItemNameIndex.current()
                .matchesDisplay(resource.item.item, resource.item.meta, expanded)) return true;
            return ItemQuery.matchesOre(resource.item, expanded);
        }
        if (resource.isFluid() && resource.fluid != null) {
            String name = resource.fluid.fluid == null ? "" : resource.fluid.fluid.toLowerCase(Locale.ROOT);
            if (name.contains(q)) return true;
            String display = resource.fluid.display == null ? "" : resource.fluid.display.toLowerCase(Locale.ROOT);
            return !display.isEmpty() && display.contains(q);
        }
        return false;
    }

    public JsonObject toJson() {
        return toJson(null, null);
    }

    /** Builds the pattern view JSON, optionally prefixed with provider node and slot. */
    public JsonObject toJson(String provider, Integer slot) {
        JsonObject o = new JsonObject();
        if (provider != null) o.addProperty("provider", provider);
        if (slot != null) o.addProperty("slot", slot.intValue());
        addFields(o);
        return o;
    }

    public void addFields(JsonObject o) {
        o.addProperty("type", type);
        o.add("inputs", resourcesJson(inputs));
        o.add("outputs", resourcesJson(outputs));
        o.addProperty("substitutes", substitutes);
        o.addProperty("beSubstitute", beSubstitute);
        o.addProperty("valid", valid);
    }

    private static JsonArray resourcesJson(List<AeStoredResource> resources) {
        JsonArray array = new JsonArray();
        if (resources != null) {
            for (AeStoredResource resource : resources) {
                if (resource == null) continue;
                JsonObject json = resource.toJson(false);
                if (json != null) array.add(json);
            }
        }
        return array;
    }
}
