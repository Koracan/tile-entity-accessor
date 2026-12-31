package com.koracan.tea.core;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;
import com.koracan.tea.model.CompactStacks;
import com.koracan.tea.model.ItemLookup;
import com.koracan.tea.model.ItemStackData;
import com.koracan.tea.model.Pos;
import com.koracan.tea.model.Roles;

final class CoreViews {

    private CoreViews() {}

    static JsonObject searchJson(SearchResult result, ItemLookup lookup) {
        JsonObject out = new JsonObject();
        JsonArray results = new JsonArray();
        CompactStacks.Names names = new CompactStacks.Names();
        for (SearchItem item : result.results) {
            JsonObject o = new JsonObject();
            o.addProperty("handle", item.handle);
            o.addProperty("kind", item.kind == null ? "" : item.kind);
            o.addProperty("name", item.name == null ? "" : item.name);
            o.add("pos", posArray(item.pos));
            if (item.machine != null) o.add("machine", item.machine.toJson());
            if (item.matches != null) o.add("matches", stackTokens(item.matches, lookup, names));
            if (item.items != null) o.add("items", stackTokens(item.items, lookup, names));
            results.add(o);
        }
        out.add("results", results);
        if (result.nextOffset != null) out.addProperty("nextCursor", String.valueOf(result.nextOffset));
        names.addTo(out);
        return out;
    }

    static JsonObject inspectJson(InspectView view, boolean includeNbt, ItemLookup lookup) {
        JsonObject out = new JsonObject();
        String handle = view.handle == null ? "" : view.handle;
        out.addProperty("handle", handle);
        out.addProperty("kind", view.kind == null ? "" : view.kind);
        out.addProperty("name", view.name == null ? "" : view.name);
        out.add("pos", posArray(view.pos));
        if (view.machine != null) out.add("machine", view.machine.toJson());

        JsonArray parts = new JsonArray();
        Map<String, Integer> partIndex = new LinkedHashMap<String, Integer>();
        for (int i = 0; i < view.parts.size(); i++) {
            InspectView.PartView part = view.parts.get(i);
            String partHandle = part == null || part.handle == null ? "" : part.handle;
            JsonArray pj = new JsonArray();
            pj.add(new JsonPrimitive(partHandle));
            pj.add(new JsonPrimitive(part == null || part.name == null ? "" : part.name));
            pj.add(new JsonPrimitive(part == null || part.kind == null ? "" : part.kind));
            parts.add(pj);
            if (!partIndex.containsKey(partHandle)) partIndex.put(partHandle, Integer.valueOf(i));
        }
        out.add("parts", parts);

        CompactStacks.Names names = new CompactStacks.Names();
        JsonObject nbt = new JsonObject();
        JsonArray slots = new JsonArray();
        Map<EmptyGroupKey, EmptyGroup> emptyGroups = new LinkedHashMap<EmptyGroupKey, EmptyGroup>();
        int slotCount = 0;
        for (InspectView.SlotView slot : view.slots) {
            if (slot == null) continue;
            slotCount++;
            String role = slot.role == null ? "" : slot.role;
            Object ownerRef = ownerRef(handle, slot.owner, partIndex);
            String io = ioString(slot.canExtract, slot.canInsert);
            if (slot.item != null) {
                JsonObject sj = new JsonObject();
                sj.addProperty("i", slot.index);
                addObjectOwner(sj, ownerRef);
                if (!Roles.STORAGE.equals(role)) sj.addProperty("role", role);
                String label = slot.label == null ? "" : slot.label;
                if (!label.equals("slot " + slot.index)) sj.addProperty("l", label);
                if (slot.capacity != 64) sj.addProperty("cap", slot.capacity);
                if (!"rw".equals(io)) sj.addProperty("io", io);
                sj.addProperty("item", CompactStacks.itemToken(slot.item, slot.item.count));
                slots.add(sj);
                names.addItem(slot.item, CompactStacks.itemDisplayName(slot.item, lookup));
                if (includeNbt && slot.item.nbt != null) {
                    String key = CompactStacks.itemKeyWithDigest(slot.item);
                    if (!nbt.has(key)) nbt.add(key, slot.item.nbt);
                }
            } else {
                EmptyGroupKey key = new EmptyGroupKey(ownerRef, role, slot.capacity, io);
                EmptyGroup group = emptyGroups.get(key);
                if (group == null) {
                    group = new EmptyGroup(ownerRef, role, slot.capacity, io);
                    emptyGroups.put(key, group);
                }
                group.indices.add(Integer.valueOf(slot.index));
            }
        }
        out.add("slots", slots);
        if (!emptyGroups.isEmpty()) {
            JsonArray empty = new JsonArray();
            for (EmptyGroup group : emptyGroups.values()) {
                JsonArray tuple = new JsonArray();
                addRangeOwner(tuple, group.ownerRef);
                tuple.add(new JsonPrimitive(group.role));
                tuple.add(new JsonPrimitive(group.capacity));
                tuple.add(new JsonPrimitive(group.io));
                tuple.add(rangesJson(group.indices));
                empty.add(tuple);
            }
            out.add("empty", empty);
        }
        out.addProperty("slotCount", slotCount);
        out.add("circuits", circuitsJson(view.circuits));
        JsonArray fluidPorts = new JsonArray();
        for (InspectView.FluidPortView port : view.fluidPorts) {
            if (port == null) continue;
            JsonObject pj = new JsonObject();
            pj.addProperty("i", port.index);
            addObjectOwner(pj, ownerRef(handle, port.owner, partIndex));
            pj.addProperty("r", port.role == null ? "" : port.role);
            pj.addProperty("l", port.label == null ? "" : port.label);
            pj.addProperty("cap", port.capacity);
            String io = ioString(port.canExtract, port.canInsert);
            if (!"rw".equals(io)) pj.addProperty("io", io);
            if (port.fluid != null) {
                pj.addProperty("fluid", CompactStacks.fluidToken(port.fluid, port.fluid.amount));
                names.addFluid(port.fluid, CompactStacks.fluidDisplayName(port.fluid));
            }
            fluidPorts.add(pj);
        }
        out.add("fluidPorts", fluidPorts);
        names.addTo(out);
        if (includeNbt && !nbt.entrySet()
            .isEmpty()) out.add("nbt", nbt);
        return out;
    }

    private static Object ownerRef(String topHandle, String rawOwner, Map<String, Integer> partIndex) {
        String owner = rawOwner == null ? "" : rawOwner;
        if (owner.equals(topHandle)) return Integer.valueOf(-1);
        Integer index = partIndex.get(owner);
        if (index != null) return index;
        return owner;
    }

    private static void addObjectOwner(JsonObject out, Object ownerRef) {
        if (ownerRef instanceof Integer) {
            int index = ((Integer) ownerRef).intValue();
            if (index >= 0) out.addProperty("o", index);
        } else {
            out.addProperty("o", (String) ownerRef);
        }
    }

    private static void addRangeOwner(JsonArray out, Object ownerRef) {
        if (ownerRef instanceof Integer) {
            out.add(new JsonPrimitive(((Integer) ownerRef).intValue()));
        } else {
            out.add(new JsonPrimitive((String) ownerRef));
        }
    }

    private static String ioString(boolean canExtract, boolean canInsert) {
        StringBuilder sb = new StringBuilder(2);
        if (canExtract) sb.append('r');
        if (canInsert) sb.append('w');
        return sb.toString();
    }

    private static JsonArray rangesJson(List<Integer> raw) {
        List<Integer> sorted = new ArrayList<Integer>(raw);
        Collections.sort(sorted);
        JsonArray ranges = new JsonArray();
        int size = sorted.size();
        int i = 0;
        while (i < size) {
            int from = sorted.get(i)
                .intValue();
            int to = from;
            i++;
            while (i < size) {
                int next = sorted.get(i)
                    .intValue();
                if (next == to) {
                    i++;
                } else if (to != Integer.MAX_VALUE && next == to + 1) {
                    to = next;
                    i++;
                } else {
                    break;
                }
            }
            if (from == to) {
                ranges.add(new JsonPrimitive(from));
            } else {
                JsonArray range = new JsonArray();
                range.add(new JsonPrimitive(from));
                range.add(new JsonPrimitive(to));
                ranges.add(range);
            }
        }
        return ranges;
    }

    private static JsonArray posArray(Pos pos) {
        JsonArray array = new JsonArray();
        array.add(new JsonPrimitive(pos == null ? 0 : pos.dim));
        array.add(new JsonPrimitive(pos == null ? 0 : pos.x));
        array.add(new JsonPrimitive(pos == null ? 0 : pos.y));
        array.add(new JsonPrimitive(pos == null ? 0 : pos.z));
        return array;
    }

    private static final class EmptyGroupKey {

        private final Object ownerRef;
        private final String role;
        private final int capacity;
        private final String io;

        EmptyGroupKey(Object ownerRef, String role, int capacity, String io) {
            this.ownerRef = ownerRef;
            this.role = role;
            this.capacity = capacity;
            this.io = io;
        }

        @Override
        public boolean equals(Object other) {
            if (this == other) return true;
            if (!(other instanceof EmptyGroupKey)) return false;
            EmptyGroupKey that = (EmptyGroupKey) other;
            return capacity == that.capacity && ownerRef.equals(that.ownerRef)
                && role.equals(that.role)
                && io.equals(that.io);
        }

        @Override
        public int hashCode() {
            int h = ownerRef.hashCode();
            h = 31 * h + role.hashCode();
            h = 31 * h + capacity;
            h = 31 * h + io.hashCode();
            return h;
        }
    }

    private static final class EmptyGroup {

        final Object ownerRef;
        final String role;
        final int capacity;
        final String io;
        final List<Integer> indices = new ArrayList<Integer>();

        EmptyGroup(Object ownerRef, String role, int capacity, String io) {
            this.ownerRef = ownerRef;
            this.role = role;
            this.capacity = capacity;
            this.io = io;
        }
    }

    static JsonObject transferJson(TransferResult result, ItemLookup lookup) {
        JsonObject o = new JsonObject();
        o.addProperty("moved", result.moved);
        o.addProperty("dryRun", result.dryRun);
        CompactStacks.Names names = new CompactStacks.Names();
        o.add("items", stackTokens(result.items, lookup, names));
        o.addProperty("toCapacityLeft", result.toCapacityLeft);
        names.addTo(o);
        return o;
    }

    static JsonObject transferJson(FluidTransferResult result) {
        JsonObject o = new JsonObject();
        o.addProperty("moved", result.moved);
        o.addProperty("dryRun", result.dryRun);
        CompactStacks.Names names = new CompactStacks.Names();
        o.addProperty("fluid", CompactStacks.fluidToken(result.fluid, result.fluid.amount));
        names.addFluid(result.fluid, CompactStacks.fluidDisplayName(result.fluid));
        o.addProperty("toCapacityLeft", result.toCapacityLeft);
        names.addTo(o);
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

    private static JsonArray stackTokens(List<ItemStackData> stacks, ItemLookup lookup, CompactStacks.Names names) {
        JsonArray array = new JsonArray();
        if (stacks == null) return array;
        for (ItemStackData stack : stacks) {
            if (stack == null) continue;
            if (names != null) names.addItem(stack, CompactStacks.itemDisplayName(stack, lookup));
            array.add(new JsonPrimitive(CompactStacks.itemToken(stack, stack.count)));
        }
        return array;
    }
}
