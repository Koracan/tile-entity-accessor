package com.koracan.tea.ae.config;

import java.util.List;
import java.util.Map;

import com.google.gson.JsonArray;
import com.google.gson.JsonNull;
import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;
import com.koracan.tea.ae.AeResourceViews;
import com.koracan.tea.ae.AeTopologyNode;
import com.koracan.tea.ae.AeViews;
import com.koracan.tea.ae.ResourceStack;
import com.koracan.tea.model.ItemLookup;

public final class AePartConfigViews {

    private AePartConfigViews() {}

    public static JsonObject partList(PartListResponse response, ItemLookup lookup) {
        JsonObject out = new JsonObject();
        JsonArray parts = new JsonArray();
        for (AePartSummary summary : response.parts) {
            parts.add(summaryJson(summary, lookup));
        }
        out.add("parts", parts);
        if (response.nextOffset != null) out.addProperty("nextCursor", String.valueOf(response.nextOffset));
        return out;
    }

    private static JsonObject summaryJson(AePartSummary summary, ItemLookup lookup) {
        AePartIdentity identity = summary.identity;
        JsonObject o = new JsonObject();
        o.addProperty("node", identity.handle);
        o.add("pos", AeViews.pos(identity.pos));
        String sideName = AeTopologyNode.sideName(identity.side);
        if (sideName != null) o.addProperty("side", sideName);
        o.addProperty("type", identity.type);
        o.addProperty("name", identity.name);
        o.add("capabilities", capabilitiesJson(summary.capabilities));
        return o;
    }

    public static JsonObject snapshot(AePartSnapshot snapshot, ItemLookup lookup) {
        AePartIdentity identity = snapshot.identity;
        JsonObject out = new JsonObject();
        JsonObject node = new JsonObject();
        node.addProperty("handle", identity.handle);
        node.add("pos", AeViews.pos(identity.pos));
        String sideName = AeTopologyNode.sideName(identity.side);
        if (sideName != null) node.addProperty("side", sideName);
        node.addProperty("type", identity.type);
        node.addProperty("name", identity.name);
        node.addProperty("network", identity.network);
        out.add("node", node);
        out.add("capabilities", capabilitiesJson(snapshot.capabilities));

        if (snapshot.capabilities.settings) {
            JsonObject settings = new JsonObject();
            if (snapshot.settings != null) {
                for (Map.Entry<String, String> entry : snapshot.settings.entrySet()) {
                    settings.addProperty(entry.getKey(), entry.getValue());
                }
            }
            out.add("settings", settings);
            JsonObject options = new JsonObject();
            if (snapshot.settingOptions != null) {
                for (Map.Entry<String, List<String>> entry : snapshot.settingOptions.entrySet()) {
                    JsonArray values = new JsonArray();
                    if (entry.getValue() != null) {
                        for (String value : entry.getValue()) {
                            if (value != null) values.add(new JsonPrimitive(value));
                        }
                    }
                    options.add(entry.getKey(), values);
                }
            }
            out.add("settingOptions", options);
        }
        if (snapshot.capabilities.priority) {
            out.addProperty("priority", snapshot.priority == null ? 0 : snapshot.priority.intValue());
        }
        if (snapshot.capabilities.filter) {
            JsonArray slots = new JsonArray();
            if (snapshot.filterSlots != null) {
                for (ResourceStack stack : snapshot.filterSlots) {
                    if (stack == null) {
                        slots.add(JsonNull.INSTANCE);
                    } else {
                        JsonObject json = AeResourceViews.stackToJson(stack, true, lookup);
                        slots.add(json == null ? JsonNull.INSTANCE : json);
                    }
                }
            }
            out.add("filterSlots", slots);
        }
        if (snapshot.capabilities.oreFilter) {
            out.addProperty("oreFilter", snapshot.oreFilter == null ? "" : snapshot.oreFilter);
        }
        if (snapshot.upgrades != null) {
            JsonObject upgrades = new JsonObject();
            for (Map.Entry<String, Integer> entry : snapshot.upgrades.entrySet()) {
                if (entry.getValue() != null) upgrades.addProperty(
                    entry.getKey(),
                    entry.getValue()
                        .intValue());
            }
            out.add("upgrades", upgrades);
        }
        if (snapshot.capabilities.levelEmitter && snapshot.levelEmitter != null) {
            out.add("levelEmitter", levelEmitterJson(snapshot.levelEmitter));
        }
        return out;
    }

    private static JsonObject capabilitiesJson(AePartCapabilities capabilities) {
        JsonObject o = new JsonObject();
        o.addProperty("settings", capabilities.settings);
        o.addProperty("priority", capabilities.priority);
        o.addProperty("filter", capabilities.filter);
        o.addProperty("oreFilter", capabilities.oreFilter);
        o.addProperty("levelEmitter", capabilities.levelEmitter);
        o.addProperty("patternProvider", capabilities.patternProvider);
        return o;
    }

    private static JsonObject levelEmitterJson(AeLevelEmitterView view) {
        JsonObject o = new JsonObject();
        if (!view.advanced) {
            o.addProperty("threshold", view.threshold);
            o.addProperty("stored", view.stored);
            return o;
        }
        JsonArray array = new JsonArray();
        for (AeLevelEmitterView.Slot slot : view.slots) {
            if (slot == null) continue;
            JsonObject s = new JsonObject();
            s.addProperty("index", slot.index);
            s.addProperty("threshold", slot.threshold);
            s.addProperty("active", slot.active);
            s.addProperty("inverted", slot.inverted);
            s.addProperty("stored", slot.stored);
            array.add(s);
        }
        o.add("slots", array);
        return o;
    }
}
