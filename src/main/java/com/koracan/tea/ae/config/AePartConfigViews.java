package com.koracan.tea.ae.config;

import java.util.ArrayList;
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
import com.koracan.tea.model.Pos;

public final class AePartConfigViews {

    private AePartConfigViews() {}

    public static JsonObject partList(PartListResponse response, ItemLookup lookup) {
        JsonObject out = new JsonObject();
        List<AePartSummary> summaries = new ArrayList<AePartSummary>();
        if (response.parts != null) {
            for (AePartSummary summary : response.parts) {
                if (summary != null && summary.identity != null) summaries.add(summary);
            }
        }
        List<Pos> positions = new ArrayList<Pos>();
        for (AePartSummary summary : summaries) {
            positions.add(summary.identity.pos);
        }
        Integer sharedDim = AeViews.sharedDim(positions);
        AeViews.TypePalette palette = new AeViews.TypePalette();
        for (AePartSummary summary : summaries) {
            palette.indexOf(summary.identity.type, summary.identity.name);
        }
        out.add("types", palette.toJson());
        JsonArray parts = new JsonArray();
        for (AePartSummary summary : summaries) {
            AePartIdentity identity = summary.identity;
            JsonArray tuple = new JsonArray();
            tuple.add(new JsonPrimitive(identity.handle));
            tuple.add(AeViews.compactPos(identity.pos, sharedDim));
            tuple.add(new JsonPrimitive(palette.indexOf(identity.type, identity.name)));
            tuple.add(new JsonPrimitive(AeViews.sideText(identity.side)));
            tuple.add(capabilityNames(summary.capabilities));
            parts.add(tuple);
        }
        out.add("parts", parts);
        if (sharedDim != null) out.addProperty("dim", sharedDim.intValue());
        if (response.nextOffset != null) out.addProperty("nextCursor", String.valueOf(response.nextOffset));
        return out;
    }

    private static JsonArray capabilityNames(AePartCapabilities capabilities) {
        JsonArray out = new JsonArray();
        if (capabilities == null) return out;
        if (capabilities.settings) out.add(new JsonPrimitive("settings"));
        if (capabilities.priority) out.add(new JsonPrimitive("priority"));
        if (capabilities.filter) out.add(new JsonPrimitive("filter"));
        if (capabilities.oreFilter) out.add(new JsonPrimitive("oreFilter"));
        if (capabilities.levelEmitter) out.add(new JsonPrimitive("levelEmitter"));
        if (capabilities.patternProvider) out.add(new JsonPrimitive("patternProvider"));
        return out;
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
        JsonObject nbt = new JsonObject();
        if (snapshot.capabilities.filter) {
            JsonArray slots = new JsonArray();
            if (snapshot.filterSlots != null) {
                for (ResourceStack stack : snapshot.filterSlots) {
                    if (stack == null) {
                        slots.add(JsonNull.INSTANCE);
                    } else {
                        String token = AeResourceViews.stackToken(stack, lookup);
                        slots.add(token.isEmpty() ? JsonNull.INSTANCE : new JsonPrimitive(token));
                        if (stack.isItem() && stack.itemData() != null && stack.itemData().nbt != null) {
                            com.koracan.tea.model.ItemStackData data = AeResourceViews.itemWithDigest(stack.itemData());
                            String key = com.koracan.tea.model.CompactStacks.itemKeyWithDigest(data);
                            if (!key.isEmpty() && !nbt.has(key)) nbt.add(key, data.nbt);
                        }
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
        if (!nbt.entrySet()
            .isEmpty()) out.add("nbt", nbt);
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
