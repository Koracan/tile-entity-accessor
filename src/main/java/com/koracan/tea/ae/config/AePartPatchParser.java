package com.koracan.tea.ae.config;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.koracan.tea.core.JsonParams;
import com.koracan.tea.mc.NbtJson;
import com.koracan.tea.model.ErrorCodes;
import com.koracan.tea.model.TeaException;

/** Pure validation/normalization of {@code ae.part.update} patches against the current part snapshot. */
final class AePartPatchParser {

    private static final Set<String> ALLOWED_FIELDS = new HashSet<String>();

    static {
        ALLOWED_FIELDS.add("node");
        ALLOWED_FIELDS.add("settings");
        ALLOWED_FIELDS.add("priority");
        ALLOWED_FIELDS.add("filterSlots");
        ALLOWED_FIELDS.add("oreFilter");
        ALLOWED_FIELDS.add("levelEmitter");
    }

    private AePartPatchParser() {}

    static AePartConfigPatch parse(JsonObject params, AePartSnapshot current) {
        if (params == null) params = new JsonObject();
        if (current == null) throw new IllegalArgumentException("current must not be null");
        String node = JsonParams.requireNonEmptyString(params, "node", "node");
        for (Map.Entry<String, JsonElement> entry : params.entrySet()) {
            String key = entry.getKey();
            if (!ALLOWED_FIELDS.contains(key)) {
                throw JsonParams.invalid("unknown parameter '" + key + "'");
            }
        }

        Map<String, String> settings = null;
        if (JsonParams.has(params, "settings")) {
            requireCapability(current, "settings", current.capabilities.settings);
            settings = parseSettings(JsonParams.requireObject(params, "settings", "settings"), current);
        }

        Integer priority = null;
        if (JsonParams.has(params, "priority")) {
            requireCapability(current, "priority", current.capabilities.priority);
            priority = Integer.valueOf(JsonParams.asInt(params.get("priority"), "priority"));
        }

        boolean hasFilterSlots = false;
        List<AePartConfigPatch.FilterSlotSpec> filterSlots = null;
        if (JsonParams.has(params, "filterSlots")) {
            requireCapability(current, "filterSlots", current.capabilities.filter);
            hasFilterSlots = true;
            filterSlots = parseFilterSlots(params.get("filterSlots"), current);
        }

        boolean hasOreFilter = false;
        String oreFilter = null;
        if (JsonParams.has(params, "oreFilter")) {
            requireCapability(current, "oreFilter", current.capabilities.oreFilter);
            hasOreFilter = true;
            oreFilter = JsonParams.requireString(params, "oreFilter", "oreFilter");
        }

        AeLevelEmitterPatch levelEmitter = null;
        if (JsonParams.has(params, "levelEmitter")) {
            requireCapability(current, "levelEmitter", current.capabilities.levelEmitter);
            levelEmitter = parseLevelEmitter(JsonParams.requireObject(params, "levelEmitter", "levelEmitter"), current);
        }

        return new AePartConfigPatch(
            node,
            settings,
            priority,
            hasFilterSlots,
            filterSlots,
            hasOreFilter,
            oreFilter,
            levelEmitter);
    }

    private static Map<String, String> parseSettings(JsonObject settingsJson, AePartSnapshot current) {
        Map<String, String> out = new LinkedHashMap<String, String>();
        for (Map.Entry<String, JsonElement> entry : settingsJson.entrySet()) {
            String name = entry.getKey();
            String path = "settings." + name;
            if (current.settings == null || !current.settings.containsKey(name)) {
                throw JsonParams.invalid("unknown setting '" + name + "'");
            }
            String value = requireString(entry.getValue(), path);
            List<String> options = current.settingOptions == null ? null : current.settingOptions.get(name);
            if (options == null || !options.contains(value)) {
                throw JsonParams.invalid("invalid value '" + value + "' for setting '" + name + "'");
            }
            out.put(name, value);
        }
        return out;
    }

    private static List<AePartConfigPatch.FilterSlotSpec> parseFilterSlots(JsonElement element,
        AePartSnapshot current) {
        if (element == null || !element.isJsonArray()) {
            throw JsonParams.invalid("parameter 'filterSlots' must be an array");
        }
        JsonArray array = element.getAsJsonArray();
        int expected = current.filterSlots == null ? 0 : current.filterSlots.size();
        if (array.size() != expected) {
            throw JsonParams
                .invalid("parameter 'filterSlots' must have exactly " + expected + " entries (live config size)");
        }
        List<AePartConfigPatch.FilterSlotSpec> out = new ArrayList<AePartConfigPatch.FilterSlotSpec>(expected);
        for (int i = 0; i < expected; i++) {
            String path = "filterSlots[" + i + "]";
            JsonElement slotElement = array.get(i);
            if (slotElement == null || slotElement.isJsonNull()) {
                out.add(null);
                continue;
            }
            if (!slotElement.isJsonObject()) {
                throw JsonParams.invalid("parameter '" + path + "' must be a resource object or null");
            }
            JsonObject spec = slotElement.getAsJsonObject();
            validateResourceSpec(spec, path);
            out.add(new AePartConfigPatch.FilterSlotSpec(path, spec));
        }
        return out;
    }

    private static AeLevelEmitterPatch parseLevelEmitter(JsonObject leJson, AePartSnapshot current) {
        if (current.levelEmitter == null) {
            throw unsupported(current, "levelEmitter");
        }
        if (current.levelEmitter.advanced) {
            return parseAdvancedLevelEmitter(leJson, current);
        }
        return parseBasicLevelEmitter(leJson, current);
    }

    private static AeLevelEmitterPatch parseBasicLevelEmitter(JsonObject leJson, AePartSnapshot current) {
        for (Map.Entry<String, JsonElement> entry : leJson.entrySet()) {
            String key = entry.getKey();
            if ("threshold".equals(key)) continue;
            if ("slots".equals(key)) throw unsupported(current, "levelEmitter.slots");
            throw JsonParams.invalid("unknown parameter 'levelEmitter." + key + "'");
        }
        Long threshold = null;
        if (JsonParams.has(leJson, "threshold")) {
            threshold = Long.valueOf(JsonParams.asLong(leJson.get("threshold"), "levelEmitter.threshold"));
        }
        return AeLevelEmitterPatch.basic(threshold);
    }

    private static AeLevelEmitterPatch parseAdvancedLevelEmitter(JsonObject leJson, AePartSnapshot current) {
        for (Map.Entry<String, JsonElement> entry : leJson.entrySet()) {
            String key = entry.getKey();
            if ("slots".equals(key)) continue;
            if ("threshold".equals(key)) throw unsupported(current, "levelEmitter.threshold");
            throw JsonParams.invalid("unknown parameter 'levelEmitter." + key + "'");
        }
        List<AeLevelEmitterPatch.Slot> slots = new ArrayList<AeLevelEmitterPatch.Slot>();
        if (!JsonParams.has(leJson, "slots")) {
            return AeLevelEmitterPatch.advancedSlots(slots);
        }
        JsonElement slotsElement = leJson.get("slots");
        if (!slotsElement.isJsonArray()) {
            throw JsonParams.invalid("parameter 'levelEmitter.slots' must be an array");
        }
        JsonArray array = slotsElement.getAsJsonArray();
        int slotCount = current.levelEmitter.slots == null ? 0 : current.levelEmitter.slots.size();
        Set<Integer> seen = new HashSet<Integer>();
        for (int i = 0; i < array.size(); i++) {
            String path = "levelEmitter.slots[" + i + "]";
            JsonElement slotElement = array.get(i);
            if (slotElement == null || !slotElement.isJsonObject()) {
                throw JsonParams.invalid("parameter '" + path + "' must be an object");
            }
            JsonObject slotJson = slotElement.getAsJsonObject();
            for (Map.Entry<String, JsonElement> entry : slotJson.entrySet()) {
                String key = entry.getKey();
                if (!"index".equals(key) && !"threshold".equals(key)
                    && !"active".equals(key)
                    && !"inverted".equals(key)) {
                    throw JsonParams.invalid("unknown parameter '" + path + "." + key + "'");
                }
            }
            if (!JsonParams.has(slotJson, "index")) {
                throw JsonParams.invalid("missing required parameter '" + path + ".index'");
            }
            int index = JsonParams.asInt(slotJson.get("index"), path + ".index");
            if (index < 0 || index >= slotCount) {
                throw JsonParams.invalid("parameter '" + path + ".index' must be between 0 and " + (slotCount - 1));
            }
            if (!seen.add(Integer.valueOf(index))) {
                throw JsonParams.invalid("duplicate level emitter slot index " + index);
            }
            Long threshold = null;
            if (JsonParams.has(slotJson, "threshold")) {
                threshold = Long.valueOf(JsonParams.asLong(slotJson.get("threshold"), path + ".threshold"));
            }
            Boolean active = null;
            if (JsonParams.has(slotJson, "active")) {
                active = Boolean.valueOf(JsonParams.optionalBoolean(slotJson, "active", path + ".active", false));
            }
            Boolean inverted = null;
            if (JsonParams.has(slotJson, "inverted")) {
                inverted = Boolean.valueOf(JsonParams.optionalBoolean(slotJson, "inverted", path + ".inverted", false));
            }
            slots.add(new AeLevelEmitterPatch.Slot(index, threshold, active, inverted));
        }
        return AeLevelEmitterPatch.advancedSlots(slots);
    }

    private static void validateResourceSpec(JsonObject spec, String path) {
        String kind;
        if (JsonParams.has(spec, "kind")) {
            kind = JsonParams.requireString(spec, "kind", path + ".kind");
            if (!"item".equals(kind) && !"fluid".equals(kind)) {
                throw JsonParams.invalid("parameter '" + path + ".kind' must be \"item\" or \"fluid\"");
            }
        } else {
            boolean hasItem = JsonParams.has(spec, "item");
            boolean hasFluid = JsonParams.has(spec, "fluid");
            if (hasItem && !hasFluid) {
                kind = "item";
            } else if (hasFluid && !hasItem) {
                kind = "fluid";
            } else {
                throw JsonParams.invalid("parameter '" + path + ".kind' is required");
            }
        }
        if ("item".equals(kind)) {
            JsonParams.requireNonEmptyString(spec, "item", path + ".item");
            if (JsonParams.has(spec, "meta")) {
                int meta = JsonParams.asInt(spec.get("meta"), path + ".meta");
                if (meta < 0) throw JsonParams.invalid("parameter '" + path + ".meta' must be >= 0");
            }
            long count = 1L;
            if (JsonParams.has(spec, "count")) {
                count = JsonParams.asLong(spec.get("count"), path + ".count");
            }
            if (count <= 0) throw JsonParams.invalid("parameter '" + path + ".count' must be a positive integer");
            if (JsonParams.has(spec, "nbt")) {
                JsonElement nbtElement = spec.get("nbt");
                if (!nbtElement.isJsonObject()) {
                    throw JsonParams.invalid("parameter '" + path + ".nbt' must be a typed NBT JSON object");
                }
                try {
                    NbtJson.toNbt(nbtElement.getAsJsonObject());
                } catch (RuntimeException e) {
                    throw JsonParams
                        .invalid("parameter '" + path + ".nbt' is not valid typed NBT JSON: " + e.getMessage());
                }
            } else if (JsonParams.has(spec, "nbtDigest")) {
                String digest = JsonParams.requireString(spec, "nbtDigest", path + ".nbtDigest");
                if (!digest.isEmpty()) {
                    throw JsonParams
                        .invalid("parameter '" + path + ".nbtDigest' cannot reconstruct an item stack without 'nbt'");
                }
            }
            return;
        }
        JsonParams.requireNonEmptyString(spec, "fluid", path + ".fluid");
        long amount = 1L;
        if (JsonParams.has(spec, "amount")) {
            amount = JsonParams.asLong(spec.get("amount"), path + ".amount");
        } else if (JsonParams.has(spec, "count")) {
            amount = JsonParams.asLong(spec.get("count"), path + ".count");
        }
        if (amount <= 0) throw JsonParams.invalid("parameter '" + path + ".amount' must be a positive integer");
    }

    private static String requireString(JsonElement element, String path) {
        if (element == null || !element.isJsonPrimitive()
            || !element.getAsJsonPrimitive()
                .isString()) {
            throw JsonParams.invalid("parameter '" + path + "' must be a string");
        }
        return element.getAsString();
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
