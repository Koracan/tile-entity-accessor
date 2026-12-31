package com.koracan.tea.ae.patterns;

import java.util.ArrayList;
import java.util.List;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;
import com.koracan.tea.ae.AeResourceViews;
import com.koracan.tea.ae.AeStoredResource;
import com.koracan.tea.ae.AeViews;
import com.koracan.tea.model.ItemLookup;
import com.koracan.tea.model.Pos;

public final class PatternViews {

    private PatternViews() {}

    public static JsonObject providerList(ProviderListResponse response) {
        JsonObject out = new JsonObject();
        List<PatternProviderSnapshot> providers = new ArrayList<PatternProviderSnapshot>();
        if (response.providers != null) {
            for (PatternProviderSnapshot provider : response.providers) {
                if (provider != null) providers.add(provider);
            }
        }
        List<Pos> positions = new ArrayList<Pos>();
        for (PatternProviderSnapshot provider : providers) {
            positions.add(provider.pos == null ? new Pos(0, 0, 0, 0) : provider.pos);
        }
        Integer sharedDim = AeViews.sharedDim(positions);
        JsonArray array = new JsonArray();
        for (PatternProviderSnapshot provider : providers) {
            Pos pos = provider.pos == null ? new Pos(0, 0, 0, 0) : provider.pos;
            JsonArray tuple = new JsonArray();
            tuple.add(new JsonPrimitive(provider.node));
            tuple.add(AeViews.compactPos(pos, sharedDim));
            tuple.add(new JsonPrimitive(AeViews.sideText(provider.side)));
            tuple.add(new JsonPrimitive(provider.type));
            tuple.add(new JsonPrimitive(provider.name));
            tuple.add(new JsonPrimitive(provider.slotCount));
            tuple.add(new JsonPrimitive(provider.usedCount()));
            array.add(tuple);
        }
        out.add("providers", array);
        if (sharedDim != null) out.addProperty("dim", sharedDim.intValue());
        if (response.nextOffset != null) out.addProperty("nextCursor", String.valueOf(response.nextOffset));
        return out;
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
                String token = AeResourceViews.storedToken(resource, lookup);
                if (!token.isEmpty()) array.add(new JsonPrimitive(token));
            }
        }
        return array;
    }
}
