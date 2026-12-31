package com.koracan.tea.core;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;

import com.koracan.tea.TeaMod;
import com.koracan.tea.model.CircuitSlotAccess;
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

    public SearchResult search(SearchRequest request) {
        List<ContainerRef> loaded = gateway.listLoaded();
        List<ContainerRef> candidates = new ArrayList<ContainerRef>();
        if (loaded != null) {
            for (ContainerRef ref : loaded) {
                if (ref == null) continue;
                if (!matchesFilters(ref, request.kind, request.dim, request.boxMin, request.boxMax, request.name))
                    continue;
                candidates.add(ref);
            }
        }

        List<SearchItem> results = new ArrayList<SearchItem>();
        int total;
        int end;
        if (request.item != null) {
            ItemQuery.Compiled itemQuery = lookup.compile(request.item);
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
            int start = Math.min(request.offset, total);
            end = (int) Math.min((long) total, (long) start + request.limit);
            for (int i = start; i < end; i++) {
                Hit hit = hits.get(i);
                results.add(toResult(hit.ref, hit.access, hit.matches, request.summary));
            }
        } else {
            Collections.sort(candidates, REF_ORDER);
            total = candidates.size();
            int start = Math.min(request.offset, total);
            end = (int) Math.min((long) total, (long) start + request.limit);
            for (int i = start; i < end; i++) {
                ContainerRef ref = candidates.get(i);
                ContainerAccess access = null;
                if (request.summary || (ref.isMachine() && ref.machine == null)) {
                    access = openQuietly(ref.handle);
                }
                results.add(toResult(ref, access, null, request.summary));
            }
        }
        return new SearchResult(results, end < total ? Integer.valueOf(end) : null);
    }

    public InspectView inspect(InspectRequest request) {
        ContainerAccess access = gateway.open(request.handle);
        String handle = access.handle() == null ? request.handle : access.handle();
        List<InspectView.PartView> parts = new ArrayList<InspectView.PartView>();
        if (access.parts() != null) {
            for (PartInfo part : access.parts()) {
                if (part == null) continue;
                parts.add(new InspectView.PartView(part.handle, part.name, part.kind));
            }
        }
        List<InspectView.SlotView> slots = new ArrayList<InspectView.SlotView>();
        for (SlotAccess slot : slotsOf(access)) {
            if (slot == null) continue;
            ItemStackData stack = slot.get(request.includeNbt);
            slots.add(
                new InspectView.SlotView(
                    slot.ownerHandle(),
                    slot.index(),
                    slot.role(),
                    slot.label(),
                    slot.capacity(),
                    slot.canInsert(),
                    slot.canExtract(),
                    stack));
        }
        List<CircuitSlotView> circuits = new ArrayList<CircuitSlotView>();
        List<CircuitSlotAccess> rawCircuits = access.circuits();
        if (rawCircuits != null) {
            for (CircuitSlotAccess circuit : rawCircuits) {
                if (circuit == null) continue;
                circuits.add(CircuitSlotView.of(circuit));
            }
        }
        List<InspectView.FluidPortView> fluidPorts = new ArrayList<InspectView.FluidPortView>();
        try {
            List<FluidPortAccess> ports = access.fluidPorts();
            if (ports != null) {
                for (FluidPortAccess port : ports) {
                    if (port == null) continue;
                    try {
                        FluidStackData raw = port.get();
                        FluidStackData fluid = raw != null && raw.amount > 0
                            && raw.fluid != null
                            && !raw.fluid.isEmpty() ? raw : null;
                        fluidPorts.add(
                            new InspectView.FluidPortView(
                                port.ownerHandle(),
                                port.index(),
                                port.role(),
                                port.label(),
                                port.capacity(),
                                port.canInsert(),
                                port.canExtract(),
                                fluid));
                    } catch (RuntimeException e) {
                        TeaMod.LOG
                            .debug("container.inspect: failed to read fluid port " + port.index() + " of " + handle, e);
                    }
                }
            }
        } catch (RuntimeException e) {
            TeaMod.LOG.debug("container.inspect: failed to read fluid ports of " + handle, e);
        }
        return new InspectView(
            handle,
            access.kind(),
            access.name(),
            access.pos(),
            access.machine(),
            request.includeNbt,
            parts,
            slots,
            circuits,
            fluidPorts);
    }

    public InspectView inspect(String handle) {
        return inspect(new InspectRequest(handle, false));
    }

    private SearchItem toResult(ContainerRef ref, ContainerAccess access, List<Match> matches, boolean summary) {
        MachineState state = ref.machine;
        if (state == null && access != null) state = access.machine();
        List<ItemStackData> matchStacks = null;
        if (matches != null) {
            List<ItemStackData> resolved = new ArrayList<ItemStackData>(matches.size());
            for (Match match : matches) resolved.add(materialize(match));
            matchStacks = ItemStacks.aggregate(resolved);
        }
        List<ItemStackData> itemStacks = null;
        if (summary) {
            List<ItemStackData> all = new ArrayList<ItemStackData>();
            if (access != null) {
                for (SlotAccess slot : slotsOf(access)) {
                    if (slot == null) continue;
                    ItemStackData stack = slot.get(false);
                    if (stack != null && stack.count > 0) all.add(stack);
                }
            }
            itemStacks = ItemStacks.aggregate(all);
        }
        return new SearchItem(ref.handle, ref.kind, ref.name, ref.pos, state, matchStacks, itemStacks);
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

    private static List<SlotAccess> slotsOf(ContainerAccess access) {
        List<SlotAccess> slots = access.slots();
        return slots == null ? Collections.<SlotAccess>emptyList() : slots;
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
