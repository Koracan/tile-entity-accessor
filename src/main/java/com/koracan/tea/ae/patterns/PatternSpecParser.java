package com.koracan.tea.ae.patterns;

import java.util.ArrayList;
import java.util.List;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.koracan.tea.ae.AeRequestParams;
import com.koracan.tea.ae.ResourceParser;
import com.koracan.tea.ae.ResourceStack;
import com.koracan.tea.model.ErrorCodes;
import com.koracan.tea.rpc.Params;

public final class PatternSpecParser {

    private PatternSpecParser() {}

    public static PatternSpecData parse(Params spec, ResourceParser resources) {
        String type = spec.requireString("type");
        if (!"crafting".equals(type) && !"processing".equals(type)) {
            throw ErrorCodes.invalidParams("parameter 'spec.type' must be \"crafting\" or \"processing\"");
        }
        boolean crafting = "crafting".equals(type);
        List<ResourceStack> inputs = parseInputs(spec, resources, crafting);
        List<ResourceStack> outputs = parseOutputs(spec, resources, crafting);
        boolean substitutes = spec.optionalBoolean("substitutes", false);
        boolean beSubstitute = spec.optionalBoolean("beSubstitute", false);
        String author = spec.optionalString("author");
        Long encodedAt = null;
        if (spec.has("encodedAt")) {
            Long value = spec.optionalLong("encodedAt");
            if (value == null || value.longValue() < 0L) {
                throw ErrorCodes.invalidParams("parameter 'spec.encodedAt' must be >= 0");
            }
            encodedAt = value;
        }
        return new PatternSpecData(type, inputs, outputs, substitutes, beSubstitute, author, encodedAt);
    }

    private static List<ResourceStack> parseInputs(Params spec, ResourceParser resources, boolean crafting) {
        JsonArray array = spec.requireArray("inputs");
        List<ResourceStack> out = new ArrayList<ResourceStack>();
        if (crafting) {
            if (array.size() != 9) {
                throw ErrorCodes
                    .invalidParams("parameter 'spec.inputs' must have exactly 9 entries for crafting patterns");
            }
            for (int i = 0; i < 9; i++) {
                String path = "spec.inputs[" + i + "]";
                JsonElement entry = array.get(i);
                if (entry == null || entry.isJsonNull()) {
                    out.add(null);
                    continue;
                }
                if (!entry.isJsonObject()) {
                    throw ErrorCodes.invalidParams("parameter '" + path + "' must be an object or null");
                }
                Params element = AeRequestParams.nested(entry.getAsJsonObject(), path);
                out.add(resources.parseSpec(element, path, 1L, true));
            }
            return out;
        }
        if (array.size() < 1 || array.size() > 9) {
            throw ErrorCodes.invalidParams("parameter 'spec.inputs' must have 1..9 entries for processing patterns");
        }
        for (int i = 0; i < array.size(); i++) {
            String path = "spec.inputs[" + i + "]";
            JsonElement entry = array.get(i);
            if (entry == null || !entry.isJsonObject()) {
                throw ErrorCodes.invalidParams("parameter '" + path + "' must be an object");
            }
            Params element = AeRequestParams.nested(entry.getAsJsonObject(), path);
            out.add(resources.parseSpec(element, path, 1L, false));
        }
        return out;
    }

    private static List<ResourceStack> parseOutputs(Params spec, ResourceParser resources, boolean crafting) {
        if (!spec.has("outputs")) {
            if (crafting) return null;
            throw ErrorCodes.invalidParams("missing required parameter 'spec.outputs'");
        }
        JsonArray array = spec.requireArray("outputs");
        if (array.size() < 1 || array.size() > 9) {
            throw ErrorCodes.invalidParams("parameter 'spec.outputs' must have 1..9 entries");
        }
        List<ResourceStack> out = new ArrayList<ResourceStack>();
        for (int i = 0; i < array.size(); i++) {
            String path = "spec.outputs[" + i + "]";
            JsonElement entry = array.get(i);
            if (entry == null || !entry.isJsonObject()) {
                throw ErrorCodes.invalidParams("parameter '" + path + "' must be an object");
            }
            Params element = AeRequestParams.nested(entry.getAsJsonObject(), path);
            out.add(resources.parseSpec(element, path, 1L, crafting));
        }
        return out;
    }
}
