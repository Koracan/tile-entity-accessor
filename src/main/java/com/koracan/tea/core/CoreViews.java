package com.koracan.tea.core;

import java.util.List;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;
import com.koracan.tea.model.ItemLookup;
import com.koracan.tea.model.ItemStackData;
import com.koracan.tea.model.Pos;

final class CoreViews {

    private CoreViews() {}

    static JsonObject searchJson(SearchResult result, ItemLookup lookup) {
        JsonObject out = new JsonObject();
        JsonArray results = new JsonArray();
        for (SearchItem item : result.results) {
            JsonObject o = new JsonObject();
            o.addProperty("handle", item.handle);
            o.addProperty("kind", item.kind == null ? "" : item.kind);
            o.addProperty("name", item.name == null ? "" : item.name);
            o.add("pos", posJson(item.pos));
            if (item.machine != null) o.add("machine", item.machine.toJson());
            if (item.matches != null) o.add("matches", stacksJson(item.matches, false, lookup));
            if (item.items != null) o.add("items", stacksJson(item.items, false, lookup));
            results.add(o);
        }
        out.add("results", results);
        if (result.nextOffset != null) out.addProperty("nextCursor", String.valueOf(result.nextOffset));
        return out;
    }

    static JsonObject inspectJson(InspectView view, boolean includeNbt, ItemLookup lookup) {
        JsonObject out = new JsonObject();
        out.addProperty("handle", view.handle == null ? "" : view.handle);
        out.addProperty("kind", view.kind == null ? "" : view.kind);
        out.addProperty("name", view.name == null ? "" : view.name);
        out.add("pos", posJson(view.pos));
        if (view.machine != null) out.add("machine", view.machine.toJson());
        JsonArray parts = new JsonArray();
        for (InspectView.PartView part : view.parts) {
            JsonObject pj = new JsonObject();
            pj.addProperty("handle", part.handle == null ? "" : part.handle);
            pj.addProperty("name", part.name == null ? "" : part.name);
            pj.addProperty("kind", part.kind == null ? "" : part.kind);
            parts.add(pj);
        }
        out.add("parts", parts);
        JsonArray slots = new JsonArray();
        for (InspectView.SlotView slot : view.slots) {
            JsonObject sj = new JsonObject();
            sj.addProperty("owner", slot.owner == null ? "" : slot.owner);
            sj.addProperty("index", slot.index);
            sj.addProperty("role", slot.role == null ? "" : slot.role);
            sj.addProperty("label", slot.label == null ? "" : slot.label);
            sj.addProperty("capacity", slot.capacity);
            sj.addProperty("canInsert", slot.canInsert);
            sj.addProperty("canExtract", slot.canExtract);
            if (slot.item != null) sj.add("item", stackJson(slot.item, includeNbt, lookup));
            slots.add(sj);
        }
        out.add("slots", slots);
        out.add("circuits", circuitsJson(view.circuits));
        JsonArray fluidPorts = new JsonArray();
        for (InspectView.FluidPortView port : view.fluidPorts) {
            JsonObject pj = new JsonObject();
            pj.addProperty("owner", port.owner == null ? "" : port.owner);
            pj.addProperty("index", port.index);
            pj.addProperty("role", port.role == null ? "" : port.role);
            pj.addProperty("label", port.label == null ? "" : port.label);
            pj.addProperty("capacity", port.capacity);
            pj.addProperty("canInsert", port.canInsert);
            pj.addProperty("canExtract", port.canExtract);
            if (port.fluid != null) pj.add("fluid", port.fluid.toJson());
            fluidPorts.add(pj);
        }
        out.add("fluidPorts", fluidPorts);
        return out;
    }

    static JsonObject transferJson(TransferResult result, ItemLookup lookup) {
        JsonObject o = new JsonObject();
        o.addProperty("moved", result.moved);
        o.addProperty("dryRun", result.dryRun);
        o.add("items", stacksJson(result.items, false, lookup));
        o.addProperty("toCapacityLeft", result.toCapacityLeft);
        return o;
    }

    static JsonObject transferJson(FluidTransferResult result) {
        JsonObject o = new JsonObject();
        o.addProperty("moved", result.moved);
        o.addProperty("dryRun", result.dryRun);
        o.add("fluid", result.fluid.toJson());
        o.addProperty("toCapacityLeft", result.toCapacityLeft);
        return o;
    }

    static JsonObject transferJson(TransferOutcome outcome, ItemLookup lookup) {
        return outcome.fluid != null ? transferJson(outcome.fluid) : transferJson(outcome.items, lookup);
    }

    static JsonObject resolveJson(ResolveResult result) {
        JsonArray candidates = new JsonArray();
        for (ItemCandidate candidate : result.candidates) {
            JsonObject candidateJson = new JsonObject();
            candidateJson.addProperty("item", candidate.item.externalId());
            if (candidate.meta != 0) candidateJson.addProperty("meta", candidate.meta);
            if (candidate.display != null && !candidate.display.isEmpty()) {
                candidateJson.addProperty("display", candidate.display);
            }
            if (candidate.displayZh != null && !candidate.displayZh.isEmpty()) {
                candidateJson.addProperty("displayZh", candidate.displayZh);
            }
            if (candidate.hasNbt) candidateJson.addProperty("hasNbt", true);
            JsonArray ores = new JsonArray();
            for (String ore : candidate.ores) ores.add(new JsonPrimitive(ore));
            candidateJson.add("ores", ores);
            candidateJson.addProperty("match", candidate.match);
            candidates.add(candidateJson);
        }
        JsonObject out = new JsonObject();
        out.addProperty("query", result.query.external());
        out.add("candidates", candidates);
        out.addProperty("total", result.total);
        if (result.nextOffset != null) out.addProperty("nextCursor", String.valueOf(result.nextOffset));
        return out;
    }

    static JsonObject circuitResultJson(MachineCircuitResult result) {
        JsonObject out = new JsonObject();
        out.addProperty("handle", result.handle == null ? "" : result.handle);
        out.add("circuits", circuitsJson(result.circuits));
        return out;
    }

    static JsonArray circuitsJson(List<CircuitSlotView> circuits) {
        JsonArray array = new JsonArray();
        if (circuits == null) return array;
        for (CircuitSlotView circuit : circuits) {
            if (circuit == null) continue;
            JsonObject o = new JsonObject();
            o.addProperty("owner", circuit.owner == null ? "" : circuit.owner);
            o.addProperty("index", circuit.index);
            o.addProperty("label", circuit.label == null ? "" : circuit.label);
            o.addProperty("circuit", circuit.circuit);
            o.addProperty("maxCircuit", circuit.maxCircuit);
            array.add(o);
        }
        return array;
    }

    private static JsonObject posJson(Pos pos) {
        JsonObject o = new JsonObject();
        o.addProperty("dim", pos == null ? 0 : pos.dim);
        o.addProperty("x", pos == null ? 0 : pos.x);
        o.addProperty("y", pos == null ? 0 : pos.y);
        o.addProperty("z", pos == null ? 0 : pos.z);
        return o;
    }

    private static JsonArray stacksJson(List<ItemStackData> stacks, boolean includeNbt, ItemLookup lookup) {
        JsonArray array = new JsonArray();
        for (ItemStackData stack : stacks) array.add(stackJson(stack, includeNbt, lookup));
        return array;
    }

    private static JsonObject stackJson(ItemStackData stack, boolean includeNbt, ItemLookup lookup) {
        return stack.toJson(includeNbt, lookup);
    }
}
