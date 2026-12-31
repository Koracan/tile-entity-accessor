package com.koracan.tea.ae.config;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import com.koracan.tea.ae.ResourceStack;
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
        List<ResourceStack> filterSlots = current.filterSlots;
        if (patch.hasFilterSlots) {
            filterSlots = new ArrayList<ResourceStack>();
            for (AePartConfigPatch.FilterSlotSpec spec : patch.filterSlots) {
                filterSlots.add(spec == null ? null : spec.spec);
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
}
