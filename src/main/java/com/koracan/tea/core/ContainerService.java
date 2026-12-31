package com.koracan.tea.core;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.koracan.tea.model.ContainerAccess;
import com.koracan.tea.model.ContainerRef;
import com.koracan.tea.model.FluidPortAccess;
import com.koracan.tea.model.FluidStackData;
import com.koracan.tea.model.ItemLookup;
import com.koracan.tea.model.ItemQuery;
import com.koracan.tea.model.ItemStackData;
import com.koracan.tea.model.MachineState;
import com.koracan.tea.model.PartInfo;
import com.koracan.tea.model.Pos;
import com.koracan.tea.model.SlotAccess;
import com.koracan.tea.model.TeaException;
import com.koracan.tea.model.WorldGateway;

/** Read-only search and inspect services over {@link WorldGateway}. */
public final class ContainerService {

    public static final int DEFAULT_LIMIT = 50;
    public static final int MAX_LIMIT = 200;

    private static final Comparator<ContainerRef> REF_ORDER = new Comparator<ContainerRef>() {

        @Override
        public int compare(ContainerRef a, ContainerRef b) {
            return compareRefs(a, b);
        }
    };

    private final WorldGateway gateway;
    private final ItemLookup lookup;

    public ContainerService(WorldGateway gateway, ItemLookup lookup) {
        this.gateway = Objects.requireNonNull(gateway, "gateway");
        this.lookup = lookup == null ? ItemLookup.empty() : lookup;
    }

    /**
     * Searches loaded containers/machines. Params: kind, dim, box{min,max}, item, name, summary, limit, cursor.
     * Malformed parameters raise RpcException(-32602).
     */
    public JsonObject search(JsonObject params) {
        JsonObject p = params == null ? new JsonObject() : params;
        String kind = JsonParams.optionalString(p, "kind", "kind");
        if (kind != null && !isValidKind(kind)) {
            throw JsonParams
                .invalid("parameter 'kind' must be one of container, chest, machine, multiblock, fluid, any");
        }
        Integer dim = JsonParams.optionalInt(p, "dim", "dim");
        int[] boxMin = null;
        int[] boxMax = null;
        JsonObject box = JsonParams.optionalObject(p, "box", "box");
        if (box != null) {
            boxMin = JsonParams.requireIntArray(box, "min", "box.min", 3);
            boxMax = JsonParams.requireIntArray(box, "max", "box.max", 3);
            for (int i = 0; i < 3; i++) {
                if (boxMin[i] > boxMax[i]) {
                    throw JsonParams.invalid("parameter 'box.min' must be <= 'box.max' on every axis");
                }
            }
        }
        String item = JsonParams.optionalString(p, "item", "item");
        String name = JsonParams.optionalString(p, "name", "name");
        boolean summary = JsonParams.optionalBoolean(p, "summary", "summary", false);
        Integer limitParam = JsonParams.optionalInt(p, "limit", "limit");
        int limit = limitParam == null ? DEFAULT_LIMIT : limitParam.intValue();
        if (limit <= 0) throw JsonParams.invalid("parameter 'limit' must be a positive integer");
        if (limit > MAX_LIMIT) limit = MAX_LIMIT;
        String cursor = JsonParams.optionalString(p, "cursor", "cursor");
        int offset = cursor == null ? 0 : parseCursor(cursor);

        List<ContainerRef> loaded = gateway.listLoaded();
        List<ContainerRef> candidates = new ArrayList<ContainerRef>();
        if (loaded != null) {
            for (ContainerRef ref : loaded) {
                if (ref == null) continue;
                if (!matchesFilters(ref, kind, dim, boxMin, boxMax, name)) continue;
                candidates.add(ref);
            }
        }

        JsonArray results = new JsonArray();
        int total;
        int end;
        if (item != null) {
            ItemQuery.Compiled itemQuery = lookup.compile(item);
            List<Hit> hits = new ArrayList<Hit>();
            for (ContainerRef ref : candidates) {
                ContainerAccess access = openQuietly(ref.handle);
                if (access == null) continue;
                List<Match> matching = new ArrayList<Match>();
                for (SlotAccess slot : slotsOf(access)) {
                    if (slot == null) continue;
                    ItemStackData stack = slot.peek();
                    if (stack != null && stack.count > 0 && itemQuery.matches(stack)) {
                        matching.add(new Match(slot, stack));
                    }
                }
                if (matching.isEmpty()) continue;
                hits.add(new Hit(ref, access, matching));
            }
            Collections.sort(hits, new Comparator<Hit>() {

                @Override
                public int compare(Hit a, Hit b) {
                    return compareRefs(a.ref, b.ref);
                }
            });
            total = hits.size();
            int start = Math.min(offset, total);
            end = (int) Math.min((long) total, (long) start + limit);
            for (int i = start; i < end; i++) {
                Hit hit = hits.get(i);
                results.add(toResult(hit.ref, hit.access, hit.matches, summary));
            }
        } else {
            Collections.sort(candidates, REF_ORDER);
            total = candidates.size();
            int start = Math.min(offset, total);
            end = (int) Math.min((long) total, (long) start + limit);
            for (int i = start; i < end; i++) {
                ContainerRef ref = candidates.get(i);
                ContainerAccess access = null;
                if (summary || (ref.isMachine() && ref.machine == null)) {
                    access = openQuietly(ref.handle);
                }
                results.add(toResult(ref, access, null, summary));
            }
        }
        JsonObject out = new JsonObject();
        out.add("results", results);
        if (end < total) out.addProperty("nextCursor", String.valueOf(end));
        return out;
    }

    /** Inspects one container/machine; full NBT is included in slot stacks only when includeNbt is true. */
    public JsonObject inspect(String handle, boolean includeNbt) {
        if (handle == null || handle.isEmpty()) throw JsonParams.invalid("parameter 'handle' must not be empty");
        ContainerAccess access = gateway.open(handle);
        JsonObject out = new JsonObject();
        out.addProperty("handle", access.handle() == null ? handle : access.handle());
        out.addProperty("kind", access.kind() == null ? "" : access.kind());
        out.addProperty("name", access.name() == null ? "" : access.name());
        out.add("pos", posJson(access.pos()));
        MachineState machine = access.machine();
        if (machine != null) out.add("machine", machine.toJson());
        JsonArray parts = new JsonArray();
        if (access.parts() != null) {
            for (PartInfo part : access.parts()) {
                if (part == null) continue;
                JsonObject pj = new JsonObject();
                pj.addProperty("handle", part.handle == null ? "" : part.handle);
                pj.addProperty("name", part.name == null ? "" : part.name);
                pj.addProperty("kind", part.kind == null ? "" : part.kind);
                parts.add(pj);
            }
        }
        out.add("parts", parts);
        JsonArray slots = new JsonArray();
        for (SlotAccess slot : slotsOf(access)) {
            if (slot == null) continue;
            JsonObject sj = new JsonObject();
            sj.addProperty("owner", slot.ownerHandle() == null ? "" : slot.ownerHandle());
            sj.addProperty("index", slot.index());
            sj.addProperty("role", slot.role() == null ? "" : slot.role());
            sj.addProperty("label", slot.label() == null ? "" : slot.label());
            sj.addProperty("capacity", slot.capacity());
            sj.addProperty("canInsert", slot.canInsert());
            sj.addProperty("canExtract", slot.canExtract());
            ItemStackData stack = slot.get(includeNbt);
            if (stack != null) sj.add("item", stack.toJson(includeNbt, lookup));
            slots.add(sj);
        }
        out.add("slots", slots);
        out.add("circuits", CircuitJson.circuitsJson(access.circuits()));
        out.add("fluidPorts", fluidPortsJson(access));
        return out;
    }

    public JsonObject inspect(String handle) {
        return inspect(handle, false);
    }

    private JsonObject toResult(ContainerRef ref, ContainerAccess access, List<Match> matches, boolean summary) {
        JsonObject o = new JsonObject();
        o.addProperty("handle", ref.handle);
        o.addProperty("kind", ref.kind == null ? "" : ref.kind);
        o.addProperty("name", ref.name == null ? "" : ref.name);
        o.add("pos", posJson(ref.pos));
        MachineState state = ref.machine;
        if (state == null && access != null) state = access.machine();
        if (state != null) o.add("machine", state.toJson());
        if (matches != null) {
            List<ItemStackData> resolved = new ArrayList<ItemStackData>(matches.size());
            for (Match match : matches) {
                resolved.add(materialize(match));
            }
            o.add("matches", stacksJson(ItemStacks.aggregate(resolved), lookup));
        }
        if (summary) {
            List<ItemStackData> all = new ArrayList<ItemStackData>();
            if (access != null) {
                for (SlotAccess slot : slotsOf(access)) {
                    if (slot == null) continue;
                    ItemStackData stack = slot.get(false);
                    if (stack != null && stack.count > 0) all.add(stack);
                }
            }
            o.add("items", stacksJson(ItemStacks.aggregate(all), lookup));
        }
        return o;
    }

    private static boolean isValidKind(String kind) {
        return "container".equals(kind) || "chest".equals(
            kind) || "machine".equals(kind) || "multiblock".equals(kind) || "fluid".equals(kind) || "any".equals(kind);
    }

    private static boolean matchesFilters(ContainerRef ref, String kind, Integer dim, int[] boxMin, int[] boxMax,
        String name) {
        if (kind != null && !"any".equals(kind) && !kind.equals(ref.kind)) return false;
        if (dim != null || boxMin != null) {
            Pos pos = ref.pos;
            if (pos == null) return false;
            if (dim != null && pos.dim != dim.intValue()) return false;
            if (boxMin != null && (pos.x < boxMin[0] || pos.x > boxMax[0]
                || pos.y < boxMin[1]
                || pos.y > boxMax[1]
                || pos.z < boxMin[2]
                || pos.z > boxMax[2])) return false;
        }
        if (name != null && !name.isEmpty()) {
            String refName = ref.name == null ? "" : ref.name;
            if (!refName.toLowerCase(Locale.ROOT)
                .contains(name.toLowerCase(Locale.ROOT))) return false;
        }
        return true;
    }

    private static int parseCursor(String cursor) {
        if (cursor.isEmpty()) throw JsonParams.invalid("parameter 'cursor' must be a non-negative integer");
        for (int i = 0; i < cursor.length(); i++) {
            char ch = cursor.charAt(i);
            if (ch < '0' || ch > '9') {
                throw JsonParams.invalid("parameter 'cursor' must be a non-negative integer");
            }
        }
        try {
            long value = Long.parseLong(cursor);
            if (value > Integer.MAX_VALUE) {
                throw JsonParams.invalid("parameter 'cursor' must be a non-negative integer");
            }
            return (int) value;
        } catch (NumberFormatException ex) {
            throw JsonParams.invalid("parameter 'cursor' must be a non-negative integer");
        }
    }

    private static int compareRefs(ContainerRef a, ContainerRef b) {
        Pos pa = a.pos;
        Pos pb = b.pos;
        int c = Integer.compare(pa == null ? 0 : pa.dim, pb == null ? 0 : pb.dim);
        if (c != 0) return c;
        c = Integer.compare(pa == null ? 0 : pa.x, pb == null ? 0 : pb.x);
        if (c != 0) return c;
        c = Integer.compare(pa == null ? 0 : pa.y, pb == null ? 0 : pb.y);
        if (c != 0) return c;
        c = Integer.compare(pa == null ? 0 : pa.z, pb == null ? 0 : pb.z);
        if (c != 0) return c;
        String ha = a.handle == null ? "" : a.handle;
        String hb = b.handle == null ? "" : b.handle;
        return ha.compareTo(hb);
    }

    private static JsonObject posJson(Pos pos) {
        JsonObject o = new JsonObject();
        o.addProperty("dim", pos == null ? 0 : pos.dim);
        o.addProperty("x", pos == null ? 0 : pos.x);
        o.addProperty("y", pos == null ? 0 : pos.y);
        o.addProperty("z", pos == null ? 0 : pos.z);
        return o;
    }

    private static JsonArray stacksJson(List<ItemStackData> stacks, ItemLookup lookup) {
        JsonArray array = new JsonArray();
        for (ItemStackData stack : stacks) {
            array.add(stack.toJson(false, lookup));
        }
        return array;
    }

    private static List<SlotAccess> slotsOf(ContainerAccess access) {
        List<SlotAccess> slots = access.slots();
        return slots == null ? Collections.<SlotAccess>emptyList() : slots;
    }

    private static JsonArray fluidPortsJson(ContainerAccess access) {
        JsonArray array = new JsonArray();
        List<FluidPortAccess> ports;
        try {
            ports = access.fluidPorts();
        } catch (RuntimeException ex) {
            return array;
        }
        if (ports == null) return array;
        for (FluidPortAccess port : ports) {
            if (port == null) continue;
            try {
                JsonObject pj = new JsonObject();
                pj.addProperty("owner", port.ownerHandle() == null ? "" : port.ownerHandle());
                pj.addProperty("index", port.index());
                pj.addProperty("role", port.role() == null ? "" : port.role());
                pj.addProperty("label", port.label() == null ? "" : port.label());
                pj.addProperty("capacity", port.capacity());
                pj.addProperty("canInsert", port.canInsert());
                pj.addProperty("canExtract", port.canExtract());
                FluidStackData fluid = port.get();
                if (fluid != null && fluid.amount > 0 && fluid.fluid != null && !fluid.fluid.isEmpty()) {
                    pj.add("fluid", fluid.toJson());
                }
                array.add(pj);
            } catch (RuntimeException ignored) {
                // A broken handler/hatch must not break inspecting the rest of the container.
            }
        }
        return array;
    }

    private ContainerAccess openQuietly(String handle) {
        try {
            Optional<ContainerAccess> opened = gateway.openIfPresent(handle);
            return opened == null ? null : opened.orElse(null);
        } catch (TeaException ex) {
            return null;
        }
    }

    private static ItemStackData materialize(Match match) {
        ItemStackData data = match.light;
        if (data.hasNbt && data.nbtDigest.isEmpty() && data.nbt == null) {
            ItemStackData resolved = match.slot.get(false);
            if (resolved != null) return resolved;
        }
        return data;
    }

    private static final class Match {

        final SlotAccess slot;
        final ItemStackData light;

        Match(SlotAccess slot, ItemStackData light) {
            this.slot = slot;
            this.light = light;
        }
    }

    private static final class Hit {

        final ContainerRef ref;
        final ContainerAccess access;
        final List<Match> matches;

        Hit(ContainerRef ref, ContainerAccess access, List<Match> matches) {
            this.ref = ref;
            this.access = access;
            this.matches = matches;
        }
    }
}
