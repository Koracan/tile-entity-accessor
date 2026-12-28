package com.koracan.bea.ae.patterns;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.koracan.bea.core.JsonParams;
import com.koracan.bea.mc.NbtJson;

/** Validated, pure-data PatternSpec used to encode one crafting or processing pattern. */
public final class PatternSpecData {

    public final String type;
    /** Crafting: 9 entries row-major, null = empty cell. Processing: 1..9 entries (no nulls). */
    public final List<JsonObject> inputs;
    /** Crafting: null when omitted, else explicit outputs to match against the recipe. Processing: 1..9 entries. */
    public final List<JsonObject> outputs;
    public final boolean substitutes;
    public final boolean beSubstitute;
    /** Optional author string, or null for the adapter default. */
    public final String author;
    /** Optional encodedAt epoch millis, or null for the adapter default (current time). */
    public final Long encodedAt;

    public PatternSpecData(String type, List<JsonObject> inputs, List<JsonObject> outputs, boolean substitutes,
        boolean beSubstitute, String author, Long encodedAt) {
        this.type = type;
        this.inputs = inputs == null ? null : Collections.unmodifiableList(new ArrayList<JsonObject>(inputs));
        this.outputs = outputs == null ? null : Collections.unmodifiableList(new ArrayList<JsonObject>(outputs));
        this.substitutes = substitutes;
        this.beSubstitute = beSubstitute;
        this.author = author;
        this.encodedAt = encodedAt;
    }

    public boolean isCrafting() {
        return "crafting".equals(type);
    }

    /** Parses and structurally validates a PatternSpec JSON object; all failures throw RpcException(-32602). */
    public static PatternSpecData parse(JsonObject spec) {
        if (spec == null) throw JsonParams.invalid("parameter 'spec' must be an object");
        String type = JsonParams.requireString(spec, "type", "spec.type");
        if (!"crafting".equals(type) && !"processing".equals(type)) {
            throw JsonParams.invalid("parameter 'spec.type' must be \"crafting\" or \"processing\"");
        }
        boolean crafting = "crafting".equals(type);
        List<JsonObject> inputs = parseInputs(spec, crafting);
        List<JsonObject> outputs = parseOutputs(spec, crafting);
        boolean substitutes = JsonParams.optionalBoolean(spec, "substitutes", "spec.substitutes", false);
        boolean beSubstitute = JsonParams.optionalBoolean(spec, "beSubstitute", "spec.beSubstitute", false);
        String author = JsonParams.optionalString(spec, "author", "spec.author");
        Long encodedAt = null;
        if (JsonParams.has(spec, "encodedAt")) {
            long value = JsonParams.asLong(spec.get("encodedAt"), "spec.encodedAt");
            if (value < 0L) throw JsonParams.invalid("parameter 'spec.encodedAt' must be >= 0");
            encodedAt = Long.valueOf(value);
        }
        return new PatternSpecData(type, inputs, outputs, substitutes, beSubstitute, author, encodedAt);
    }

    private static List<JsonObject> parseInputs(JsonObject spec, boolean crafting) {
        if (!JsonParams.has(spec, "inputs")) throw JsonParams.invalid("missing required parameter 'spec.inputs'");
        JsonElement element = spec.get("inputs");
        if (!element.isJsonArray()) throw JsonParams.invalid("parameter 'spec.inputs' must be an array");
        JsonArray array = element.getAsJsonArray();
        List<JsonObject> out = new ArrayList<JsonObject>();
        if (crafting) {
            if (array.size() != 9) {
                throw JsonParams.invalid("parameter 'spec.inputs' must have exactly 9 entries for crafting patterns");
            }
            for (int i = 0; i < 9; i++) {
                JsonElement entry = array.get(i);
                String path = "spec.inputs[" + i + "]";
                if (entry == null || entry.isJsonNull()) {
                    out.add(null);
                    continue;
                }
                if (!entry.isJsonObject()) {
                    throw JsonParams.invalid("parameter '" + path + "' must be an object or null");
                }
                JsonObject obj = entry.getAsJsonObject();
                validateResourceSpec(obj, path, true);
                out.add(obj);
            }
            return out;
        }
        if (array.size() < 1 || array.size() > 9) {
            throw JsonParams.invalid("parameter 'spec.inputs' must have 1..9 entries for processing patterns");
        }
        for (int i = 0; i < array.size(); i++) {
            JsonElement entry = array.get(i);
            String path = "spec.inputs[" + i + "]";
            if (entry == null || !entry.isJsonObject()) {
                throw JsonParams.invalid("parameter '" + path + "' must be an object");
            }
            JsonObject obj = entry.getAsJsonObject();
            validateResourceSpec(obj, path, false);
            out.add(obj);
        }
        return out;
    }

    private static List<JsonObject> parseOutputs(JsonObject spec, boolean crafting) {
        if (!JsonParams.has(spec, "outputs")) {
            if (crafting) return null;
            throw JsonParams.invalid("missing required parameter 'spec.outputs'");
        }
        JsonElement element = spec.get("outputs");
        if (!element.isJsonArray()) throw JsonParams.invalid("parameter 'spec.outputs' must be an array");
        JsonArray array = element.getAsJsonArray();
        if (array.size() < 1 || array.size() > 9) {
            throw JsonParams.invalid("parameter 'spec.outputs' must have 1..9 entries");
        }
        List<JsonObject> out = new ArrayList<JsonObject>();
        for (int i = 0; i < array.size(); i++) {
            JsonElement entry = array.get(i);
            String path = "spec.outputs[" + i + "]";
            if (entry == null || !entry.isJsonObject()) {
                throw JsonParams.invalid("parameter '" + path + "' must be an object");
            }
            JsonObject obj = entry.getAsJsonObject();
            validateResourceSpec(obj, path, crafting);
            out.add(obj);
        }
        return out;
    }

    private static void validateResourceSpec(JsonObject obj, String path, boolean itemsOnly) {
        String kind;
        if (JsonParams.has(obj, "kind")) {
            kind = JsonParams.requireString(obj, "kind", path + ".kind");
            if (!"item".equals(kind) && !"fluid".equals(kind)) {
                throw JsonParams.invalid("parameter '" + path + ".kind' must be \"item\" or \"fluid\"");
            }
        } else {
            boolean hasItem = JsonParams.has(obj, "item");
            boolean hasFluid = JsonParams.has(obj, "fluid");
            if (hasItem && !hasFluid) {
                kind = "item";
            } else if (hasFluid && !hasItem) {
                kind = "fluid";
            } else {
                throw JsonParams.invalid("parameter '" + path + ".kind' is required");
            }
        }
        if ("item".equals(kind)) {
            JsonParams.requireNonEmptyString(obj, "item", path + ".item");
            if (JsonParams.has(obj, "meta")) {
                int meta = JsonParams.asInt(obj.get("meta"), path + ".meta");
                if (meta < 0) throw JsonParams.invalid("parameter '" + path + ".meta' must be >= 0");
            }
            if (JsonParams.has(obj, "count")) {
                long count = JsonParams.asLong(obj.get("count"), path + ".count");
                if (count <= 0L) throw JsonParams.invalid("parameter '" + path + ".count' must be positive");
            }
            validateNbtFields(obj, path);
            return;
        }
        if (itemsOnly) {
            throw JsonParams.invalid("parameter '" + path + "' must be an item ResourceSpec, not a fluid");
        }
        JsonParams.requireNonEmptyString(obj, "fluid", path + ".fluid");
        if (JsonParams.has(obj, "amount")) {
            long amount = JsonParams.asLong(obj.get("amount"), path + ".amount");
            if (amount <= 0L) throw JsonParams.invalid("parameter '" + path + ".amount' must be positive");
        }
        if (JsonParams.has(obj, "count")) {
            long count = JsonParams.asLong(obj.get("count"), path + ".count");
            if (count <= 0L) throw JsonParams.invalid("parameter '" + path + ".count' must be positive");
        }
    }

    private static void validateNbtFields(JsonObject obj, String path) {
        if (JsonParams.has(obj, "nbt")) {
            JsonElement nbt = obj.get("nbt");
            if (!nbt.isJsonObject()) {
                throw JsonParams.invalid("parameter '" + path + ".nbt' must be a typed NBT JSON object");
            }
            try {
                NbtJson.toNbt(nbt.getAsJsonObject());
            } catch (RuntimeException e) {
                throw JsonParams.invalid("parameter '" + path + ".nbt' is not valid typed NBT JSON: " + e.getMessage());
            }
        } else if (JsonParams.has(obj, "nbtDigest")) {
            String digest = JsonParams.requireString(obj, "nbtDigest", path + ".nbtDigest");
            if (!digest.isEmpty()) {
                throw JsonParams
                    .invalid("parameter '" + path + ".nbtDigest' cannot reconstruct an item stack without 'nbt'");
            }
        }
    }
}
