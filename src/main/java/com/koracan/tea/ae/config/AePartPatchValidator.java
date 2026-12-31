package com.koracan.tea.ae.config;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import com.koracan.tea.ae.ResourceStack;
import com.koracan.tea.model.ErrorCodes;
import com.koracan.tea.model.TeaException;

final class AePartPatchValidator {

    private AePartPatchValidator() {}

    static AePartConfigPatch validate(AePartUpdateRequest request, AePartSnapshot current) {
        if (current == null) throw new IllegalArgumentException("current must not be null");
        Map<String, String> settings = null;
        if (request.settings != null) {
            requireCapability(current, "settings", current.capabilities.settings);
            settings = validateSettings(request.settings, current);
        }
        if (request.priority != null) {
            requireCapability(current, "priority", current.capabilities.priority);
        }
        List<AePartConfigPatch.FilterSlotSpec> filterSlots = null;
        if (request.hasFilterSlots) {
            requireCapability(current, "filterSlots", current.capabilities.filter);
            int expected = current.filterSlots == null ? 0 : current.filterSlots.size();
            int provided = request.filterSlots == null ? 0 : request.filterSlots.size();
            if (provided != expected) {
                throw ErrorCodes.invalidParams(
                    "parameter 'filterSlots' must have exactly " + expected + " entries (live config size)");
            }
            filterSlots = new ArrayList<AePartConfigPatch.FilterSlotSpec>(expected);
            for (int i = 0; i < expected; i++) {
                ResourceStack spec = request.filterSlots.get(i);
                if (spec == null) {
                    filterSlots.add(null);
                } else {
                    filterSlots.add(new AePartConfigPatch.FilterSlotSpec("filterSlots[" + i + "]", spec));
                }
            }
        }
        if (request.hasOreFilter) {
            requireCapability(current, "oreFilter", current.capabilities.oreFilter);
        }
        AeLevelEmitterPatch levelEmitter = null;
        if (request.levelEmitter != null) {
            requireCapability(current, "levelEmitter", current.capabilities.levelEmitter);
            levelEmitter = validateLevelEmitter(request.levelEmitter, current);
        }
        return new AePartConfigPatch(
            request.node,
            settings,
            request.priority,
            request.hasFilterSlots,
            filterSlots,
            request.hasOreFilter,
            request.oreFilter,
            levelEmitter);
    }

    private static Map<String, String> validateSettings(Map<String, String> settings, AePartSnapshot current) {
        Map<String, String> out = new LinkedHashMap<String, String>();
        for (Map.Entry<String, String> entry : settings.entrySet()) {
            String name = entry.getKey();
            String value = entry.getValue();
            if (current.settings == null || !current.settings.containsKey(name)) {
                throw ErrorCodes.invalidParams("unknown setting '" + name + "'");
            }
            List<String> options = current.settingOptions == null ? null : current.settingOptions.get(name);
            if (options == null || !options.contains(value)) {
                throw ErrorCodes.invalidParams("invalid value '" + value + "' for setting '" + name + "'");
            }
            out.put(name, value);
        }
        return out;
    }

    private static AeLevelEmitterPatch validateLevelEmitter(AeLevelEmitterUpdate update, AePartSnapshot current) {
        if (current.levelEmitter == null) {
            throw unsupported(current, "levelEmitter");
        }
        if (current.levelEmitter.advanced) {
            if (update.hasThreshold) throw unsupported(current, "levelEmitter.threshold");
            List<AeLevelEmitterPatch.Slot> slots = new ArrayList<AeLevelEmitterPatch.Slot>();
            if (!update.hasSlots) return AeLevelEmitterPatch.advancedSlots(slots);
            int slotCount = current.levelEmitter.slots == null ? 0 : current.levelEmitter.slots.size();
            Set<Integer> seen = new HashSet<Integer>();
            for (int i = 0; i < update.slots.size(); i++) {
                AeLevelEmitterUpdate.SlotUpdate slot = update.slots.get(i);
                String path = "levelEmitter.slots[" + i + "]";
                if (slot.index < 0 || slot.index >= slotCount) {
                    throw ErrorCodes
                        .invalidParams("parameter '" + path + ".index' must be between 0 and " + (slotCount - 1));
                }
                if (!seen.add(Integer.valueOf(slot.index))) {
                    throw ErrorCodes.invalidParams("duplicate level emitter slot index " + slot.index);
                }
                slots.add(new AeLevelEmitterPatch.Slot(slot.index, slot.threshold, slot.active, slot.inverted));
            }
            return AeLevelEmitterPatch.advancedSlots(slots);
        }
        if (update.hasSlots) throw unsupported(current, "levelEmitter.slots");
        return AeLevelEmitterPatch.basic(update.hasThreshold ? update.threshold : null);
    }

    private static void requireCapability(AePartSnapshot current, String field, boolean supported) {
        if (!supported) throw unsupported(current, field);
    }

    private static TeaException unsupported(AePartSnapshot current, String field) {
        return new TeaException(
            ErrorCodes.UNSUPPORTED,
            "AE node " + current.identity.handle + " does not support " + field);
    }
}
