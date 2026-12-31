package com.koracan.tea.ae.patterns;

import java.util.List;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.koracan.tea.ae.AeResourceViews;
import com.koracan.tea.ae.AeStoredResource;
import com.koracan.tea.ae.AeTopologyNode;
import com.koracan.tea.ae.AeViews;
import com.koracan.tea.model.ItemLookup;
import com.koracan.tea.model.Pos;

public final class PatternViews {

    private PatternViews() {}

    public static JsonObject providerList(ProviderListResponse response) {
        JsonObject out = new JsonObject();
        JsonArray array = new JsonArray();
        for (PatternProviderSnapshot provider : response.providers) {
            if (provider != null) array.add(providerJson(provider));
        }
        out.add("providers", array);
        if (response.nextOffset != null) out.addProperty("nextCursor", String.valueOf(response.nextOffset));
        return out;
    }

    private static JsonObject providerJson(PatternProviderSnapshot provider) {
        JsonObject o = new JsonObject();
        o.addProperty("node", provider.node);
        o.add("pos", AeViews.pos(provider.pos == null ? new Pos(0, 0, 0, 0) : provider.pos));
        String sideName = AeTopologyNode.sideName(provider.side);
        if (sideName != null) o.addProperty("side", sideName);
        o.addProperty("type", provider.type);
        o.addProperty("name", provider.name);
        JsonObject patternSlots = new JsonObject();
        patternSlots.addProperty("size", provider.slotCount);
        patternSlots.addProperty("used", provider.usedCount());
        o.add("patternSlots", patternSlots);
        return o;
    }

    public static JsonObject patternList(PatternListResponse response, ItemLookup lookup) {
        JsonObject out = new JsonObject();
        JsonArray array = new JsonArray();
        for (PatternListEntry entry : response.entries) {
            if (entry == null || entry.view == null) continue;
            array.add(patternJson(entry.view, entry.provider, Integer.valueOf(entry.slot), lookup));
        }
        out.add("patterns", array);
        if (response.nextOffset != null) out.addProperty("nextCursor", String.valueOf(response.nextOffset));
        return out;
    }

    public static JsonObject patternAdd(PatternAddResponse response, ItemLookup lookup) {
        JsonObject out = new JsonObject();
        out.addProperty("provider", response.provider);
        out.addProperty("slot", response.slot);
        out.add("pattern", patternJson(response.view, null, null, lookup));
        return out;
    }

    public static JsonObject patternRemove(PatternRemoveResponse response, ItemLookup lookup) {
        JsonObject out = new JsonObject();
        out.add("removed", patternJson(response.removed, null, null, lookup));
        return out;
    }

    public static JsonObject patternJson(PatternViewData view, String provider, Integer slot, ItemLookup lookup) {
        JsonObject o = new JsonObject();
        if (provider != null) o.addProperty("provider", provider);
        if (slot != null) o.addProperty("slot", slot.intValue());
        addFields(o, view == null ? PatternViewData.invalid() : view, lookup);
        return o;
    }

    private static void addFields(JsonObject o, PatternViewData view, ItemLookup lookup) {
        o.addProperty("type", view.type);
        o.add("inputs", resourcesJson(view.inputs, lookup));
        o.add("outputs", resourcesJson(view.outputs, lookup));
        o.addProperty("substitutes", view.substitutes);
        o.addProperty("beSubstitute", view.beSubstitute);
        o.addProperty("valid", view.valid);
    }

    private static JsonArray resourcesJson(List<AeStoredResource> resources, ItemLookup lookup) {
        JsonArray array = new JsonArray();
        if (resources != null) {
            for (AeStoredResource resource : resources) {
                if (resource == null) continue;
                JsonObject json = AeResourceViews.storedToJson(resource, false, lookup);
                if (json != null) array.add(json);
            }
        }
        return array;
    }
}
