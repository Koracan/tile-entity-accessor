package com.koracan.tea.ae.config;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import com.google.gson.JsonObject;
import com.koracan.tea.core.JsonParams;
import com.koracan.tea.mc.NbtJson;
import com.koracan.tea.model.ErrorCodes;
import com.koracan.tea.model.TeaException;

/** In-memory fake access backing service/API tests without any AE2 or Minecraft runtime. */
final class FakePartConfigAccess implements AePartConfigAccess {

    private final Map<String, List<String>> networkNodes = new LinkedHashMap<String, List<String>>();
    private final Map<String, AePartSnapshot> snapshots = new LinkedHashMap<String, AePartSnapshot>();
    final List<AePartConfigPatch> appliedPatches = new ArrayList<AePartConfigPatch>();

    void addPart(String networkHandle, AePartSnapshot snapshot) {
        List<String> nodes = networkNodes.get(networkHandle);
        if (nodes == null) {
            nodes = new ArrayList<String>();
            networkNodes.put(networkHandle, nodes);
        }
        nodes.add(snapshot.identity.handle);
        snapshots.put(snapshot.identity.handle, snapshot);
    }

    AePartConfigPatch lastPatch() {
        return appliedPatches.isEmpty() ? null : appliedPatches.get(appliedPatches.size() - 1);
    }

    AePartSnapshot current(String nodeHandle) {
        return snapshots.get(nodeHandle);
    }

    @Override
    public List<AePartSummary> listParts(String networkHandle) {
        List<String> nodes = networkNodes.get(networkHandle);
        if (nodes == null) {
            throw new TeaException(ErrorCodes.UNKNOWN_HANDLE, "Unknown AE network handle: " + networkHandle);
        }
        List<AePartSummary> out = new ArrayList<AePartSummary>();
        for (String node : nodes) {
            AePartSnapshot snapshot = snapshots.get(node);
            if (snapshot != null) out.add(new AePartSummary(snapshot.identity, snapshot.capabilities));
        }
        return out;
    }

    @Override
    public AePartSnapshot readPart(String nodeHandle) {
        AePartSnapshot snapshot = snapshots.get(nodeHandle);
        if (snapshot == null) {
            throw new TeaException(ErrorCodes.UNKNOWN_HANDLE, "Unknown AE node handle: " + nodeHandle);
        }
        return snapshot;
    }

    @Override
    public void applyPatch(AePartConfigPatch patch) {
        AePartSnapshot current = readPart(patch.node);
        appliedPatches.add(patch);
        snapshots.put(patch.node, apply(current, patch));
    }

    private static AePartSnapshot apply(AePartSnapshot current, AePartConfigPatch patch) {
        Map<String, String> settings = current.settings;
        if (patch.settings != null) {
            settings = new LinkedHashMap<String, String>();
            if (current.settings != null) settings.putAll(current.settings);
            settings.putAll(patch.settings);
        }
        Integer priority = patch.priority != null ? patch.priority : current.priority;
        List<JsonObject> filterSlots = current.filterSlots;
        if (patch.hasFilterSlots) {
            filterSlots = new ArrayList<JsonObject>();
            for (AePartConfigPatch.FilterSlotSpec spec : patch.filterSlots) {
                if (spec == null || spec.spec == null) {
                    filterSlots.add(null);
                } else {
                    filterSlots.add(resourceFromSpec(spec.spec));
                }
            }
        }
        String oreFilter = patch.hasOreFilter ? patch.oreFilter : current.oreFilter;
        AeLevelEmitterView levelEmitter = current.levelEmitter;
        if (patch.levelEmitter != null) {
            if (patch.levelEmitter.advanced && current.levelEmitter != null && current.levelEmitter.advanced) {
                List<AeLevelEmitterView.Slot> slots = new ArrayList<AeLevelEmitterView.Slot>();
                for (AeLevelEmitterView.Slot old : current.levelEmitter.slots) {
                    AeLevelEmitterView.Slot updated = old;
                    for (AeLevelEmitterPatch.Slot change : patch.levelEmitter.slots) {
                        if (change.index != old.index) continue;
                        updated = new AeLevelEmitterView.Slot(
                            old.index,
                            change.threshold != null ? change.threshold.longValue() : old.threshold,
                            change.active != null ? change.active.booleanValue() : old.active,
                            change.inverted != null ? change.inverted.booleanValue() : old.inverted,
                            old.stored);
                    }
                    slots.add(updated);
                }
                levelEmitter = AeLevelEmitterView.advancedSlots(slots);
            } else if (!patch.levelEmitter.advanced && current.levelEmitter != null && !current.levelEmitter.advanced) {
                long threshold = patch.levelEmitter.threshold != null ? patch.levelEmitter.threshold.longValue()
                    : current.levelEmitter.threshold;
                levelEmitter = AeLevelEmitterView.basic(threshold, current.levelEmitter.stored);
            }
        }
        return new AePartSnapshot(
            current.identity,
            current.capabilities,
            settings,
            current.settingOptions,
            priority,
            filterSlots,
            oreFilter,
            current.upgrades,
            levelEmitter);
    }

    private static JsonObject resourceFromSpec(JsonObject spec) {
        String kind;
        if (JsonParams.has(spec, "kind")) {
            kind = spec.get("kind")
                .getAsString();
        } else {
            kind = JsonParams.has(spec, "item") ? "item" : "fluid";
        }
        JsonObject out = new JsonObject();
        if ("item".equals(kind)) {
            out.addProperty("kind", "item");
            out.addProperty(
                "item",
                spec.get("item")
                    .getAsString());
            if (JsonParams.has(spec, "meta")) out.addProperty(
                "meta",
                spec.get("meta")
                    .getAsInt());
            long count = JsonParams.has(spec, "count") ? spec.get("count")
                .getAsLong() : 1L;
            out.addProperty("count", count);
            if (JsonParams.has(spec, "nbt")) {
                out.add("nbt", spec.get("nbt"));
                out.addProperty("nbtDigest", NbtJson.digest(spec.getAsJsonObject("nbt")));
            }
        } else {
            out.addProperty("kind", "fluid");
            out.addProperty(
                "fluid",
                spec.get("fluid")
                    .getAsString());
            long amount = 1L;
            if (JsonParams.has(spec, "amount")) {
                amount = spec.get("amount")
                    .getAsLong();
            } else if (JsonParams.has(spec, "count")) {
                amount = spec.get("count")
                    .getAsLong();
            }
            out.addProperty("amount", amount);
        }
        return out;
    }
}
