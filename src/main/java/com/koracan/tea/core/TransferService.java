package com.koracan.tea.core;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Predicate;

import com.koracan.tea.model.ContainerAccess;
import com.koracan.tea.model.ErrorCodes;
import com.koracan.tea.model.FluidPortAccess;
import com.koracan.tea.model.FluidQuery;
import com.koracan.tea.model.FluidStackData;
import com.koracan.tea.model.ItemLookup;
import com.koracan.tea.model.ItemQuery;
import com.koracan.tea.model.ItemStackData;
import com.koracan.tea.model.PartInfo;
import com.koracan.tea.model.Roles;
import com.koracan.tea.model.SlotAccess;
import com.koracan.tea.model.TeaException;
import com.koracan.tea.model.WorldGateway;

/**
 * Slot level transfer logic. All changes are simulated on an in-memory working copy first; when the write phase fails
 * every slot already written is restored from the snapshot taken before the first write. When source and target
 * overlap (same container), a source slot only moves items into target slots that precede it in the target order,
 * which compacts stacks into earlier slots and makes whole-container self transfers a safe no-op for full stacks.
 */
public final class TransferService {

    private final WorldGateway gateway;
    private final ItemLookup lookup;

    public TransferService(WorldGateway gateway, ItemLookup lookup) {
        this.gateway = Objects.requireNonNull(gateway, "gateway");
        this.lookup = lookup == null ? ItemLookup.empty() : lookup;
    }

    /**
     * Transfers up to maxCount items matching itemQuery from the source selection into the target selection.
     * maxCount {@code <= 0} moves nothing; use {@link Integer#MAX_VALUE} for unlimited.
     */
    public TransferResult transfer(SlotSelector from, SlotSelector to, String itemQuery, int maxCount, boolean dryRun) {
        if (from == null || to == null) throw new IllegalArgumentException("from and to selectors are required");
        ContainerAccess fromAccess = gateway.open(from.handle);
        ContainerAccess toAccess = to.handle.equals(from.handle) ? fromAccess : gateway.open(to.handle);
        List<SlotAccess> sources = selectSlots(fromAccess, from);
        List<SlotAccess> targets = selectSlots(toAccess, to);
        final ItemQuery.Compiled query = lookup.compile(itemQuery);
        return moveSlotsInternal(sources, targets, new Predicate<ItemStackData>() {

            @Override
            public boolean test(ItemStackData stack) {
                return query.matches(stack);
            }
        }, maxCount, dryRun, false);
    }

    /**
     * Transfers up to maxAmount mB of fluid matching fluidQuery from the source selection into the target selection.
     * maxAmount {@code <= 0} moves nothing; use {@link Integer#MAX_VALUE} for unlimited.
     */
    public FluidTransferResult transferFluid(FluidSelector from, FluidSelector to, String fluidQuery, int maxAmount,
        boolean dryRun) {
        if (from == null || to == null) throw new IllegalArgumentException("from and to selectors are required");
        ContainerAccess fromAccess = gateway.open(from.handle);
        ContainerAccess toAccess = to.handle.equals(from.handle) ? fromAccess : gateway.open(to.handle);
        List<FluidPortAccess> sources = selectFluidPorts(fromAccess, from);
        List<FluidPortAccess> targets = selectFluidPorts(toAccess, to);
        return moveFluid(sources, targets, fluidQuery, maxAmount, dryRun);
    }

    /**
     * Resolves a fluid selector against a container. An explicit port index selects that logical port; otherwise the
     * role filters ports and defaults to {@code all}. Exactly one port is required for an explicit index.
     */
    public static List<FluidPortAccess> selectFluidPorts(ContainerAccess access, FluidSelector selector) {
        if (access == null) throw new IllegalArgumentException("access");
        if (selector == null) throw new IllegalArgumentException("selector");
        List<FluidPortAccess> all = safeFluidPorts(access);
        if (selector.port != null) {
            int wanted = selector.port.intValue();
            List<FluidPortAccess> out = new ArrayList<FluidPortAccess>();
            for (FluidPortAccess port : all) {
                if (port == null) continue;
                if (port.index() == wanted) out.add(port);
            }
            if (out.isEmpty()) {
                throw JsonParams.invalid("fluid port " + wanted + " does not exist on " + access.handle());
            }
            return out;
        }
        String role = selector.role == null || selector.role.isEmpty() ? Roles.ALL : selector.role;
        if (!isKnownRole(role)) {
            throw JsonParams.invalid("unknown role '" + role + "'");
        }
        List<FluidPortAccess> ports = access.fluidPortsByRole(role);
        return ports == null ? new ArrayList<FluidPortAccess>() : new ArrayList<FluidPortAccess>(ports);
    }

    /**
     * Core fluid transfer: moves up to maxAmount mB of the first matching fluid type from sources to targets. Both
     * sides are simulated first (handler fill/drain with simulate=true); only the transferable amount is applied.
     * Incompatible target fluids or an unfillable/drainable port yield moved=0 with no mutation. Supports dryRun.
     */
    public static FluidTransferResult moveFluid(List<FluidPortAccess> sources, List<FluidPortAccess> targets,
        String fluidQuery, int maxAmount, boolean dryRun) {
        Objects.requireNonNull(sources, "sources");
        Objects.requireNonNull(targets, "targets");
        int limit = Math.max(0, maxAmount);
        List<FluidPortEntry> sourceEntries = registerFluidEntries(sources);
        List<FluidPortEntry> targetEntries = registerFluidEntries(targets);
        Set<String> sourceKeys = new HashSet<String>();
        for (FluidPortEntry entry : sourceEntries) sourceKeys.add(entry.key);

        FluidStackData chosen = null;
        for (FluidPortEntry src : sourceEntries) {
            if (!src.canExtract) continue;
            FluidStackData cur = src.initial;
            if (cur == null || cur.amount <= 0) continue;
            if (!FluidQuery.matches(cur, fluidQuery)) continue;
            chosen = cur;
            break;
        }
        if (chosen == null || limit <= 0) {
            String name = chosen != null ? chosen.fluid : (fluidQuery == null ? "" : fluidQuery);
            FluidStackData empty = new FluidStackData(name, 0, chosen == null ? "" : chosen.display);
            return new FluidTransferResult(0, dryRun, empty, fluidCapacityLeft(targetEntries, null));
        }

        List<FluidAlloc> sourceAvail = new ArrayList<FluidAlloc>();
        long totalAvailable = 0L;
        for (FluidPortEntry src : sourceEntries) {
            if (totalAvailable >= limit) break;
            if (!src.canExtract) continue;
            FluidStackData cur = src.initial;
            if (cur == null || cur.amount <= 0 || !cur.sameFluid(chosen)) continue;
            int offer = (int) Math.min((long) cur.amount, (long) limit);
            if (offer <= 0) continue;
            FluidStackData sim = simulateDrain(src.port, offer);
            if (sim == null || sim.amount <= 0 || !sim.sameFluid(chosen)) continue;
            int avail = Math.min(offer, sim.amount);
            if (avail <= 0) continue;
            sourceAvail.add(new FluidAlloc(src.port, avail));
            totalAvailable += avail;
        }

        List<FluidAlloc> targetPlan = new ArrayList<FluidAlloc>();
        long totalTarget = 0L;
        for (FluidPortEntry tgt : targetEntries) {
            if (totalTarget >= limit) break;
            if (sourceKeys.contains(tgt.key)) continue;
            if (!tgt.canInsert) continue;
            int cap = tgt.capacity();
            if (cap <= 0) continue;
            FluidStackData cur = tgt.initial;
            if (cur != null && cur.amount > 0 && !cur.sameFluid(chosen)) continue;
            int used = cur == null ? 0 : Math.max(0, cur.amount);
            int space = cap - used;
            if (space <= 0) continue;
            int propose = (int) Math.min((long) space, (long) limit);
            if (propose <= 0) continue;
            int accepted = simulateFill(tgt.port, chosen.withAmount(propose));
            accepted = Math.max(0, Math.min(accepted, propose));
            if (accepted <= 0) continue;
            targetPlan.add(new FluidAlloc(tgt.port, accepted));
            totalTarget += accepted;
        }

        long plannedMoved = Math.min((long) limit, Math.min(totalAvailable, totalTarget));
        int moved = (int) Math.max(0L, plannedMoved);
        List<FluidAlloc> sourceApply = allocateFluid(sourceAvail, moved);
        List<FluidAlloc> targetApply = allocateFluid(targetPlan, moved);
        if (dryRun || moved <= 0) {
            int capacityLeft = dryRun ? fluidCapacityLeft(targetEntries, netFluidDelta(sourceApply, targetApply))
                : fluidCapacityLeft(targetEntries, null);
            return new FluidTransferResult(moved, dryRun, chosen.withAmount(moved), capacityLeft);
        }

        return applyFluidTransfer(chosen, sourceApply, targetApply, targetEntries);
    }

    /**
     * Resolves a selector against a container. Plain containers accept an explicit slot index or a role (default
     * {@code all}); machines and physical machine parts accept an explicit owner part handle plus slot index, or a
     * role ({@code input}, {@code output} or {@code storage}), optionally scoped to an owner part.
     */
    public static List<SlotAccess> selectSlots(ContainerAccess access, SlotSelector selector) {
        if (access == null) throw new IllegalArgumentException("access");
        if (selector == null) throw new IllegalArgumentException("selector");
        String owner = selector.owner == null || selector.owner.isEmpty() ? null : selector.owner;
        if (owner != null) validateOwner(access, owner);
        if (isMachineKind(access.kind())) {
            if (selector.slot != null) {
                if (owner == null) {
                    throw JsonParams.invalid(
                        "explicit slot selection on machines requires 'owner' (use owner + slot, or role 'input', 'output' or 'storage')");
                }
                return selectExactSlot(access, owner, selector.slot.intValue());
            }
            String role = selector.role;
            if (role == null || role.isEmpty()) {
                throw JsonParams.invalid("role is required for machines ('input', 'output' or 'storage')");
            }
            if (!isMachineRole(role)) {
                throw JsonParams
                    .invalid("role for machines must be 'input', 'output' or 'storage', got '" + role + "'");
            }
            return selectRoleSlots(access, role, owner);
        }
        if (selector.slot != null) {
            return selectExactSlot(access, owner, selector.slot.intValue());
        }
        String role = selector.role == null || selector.role.isEmpty() ? Roles.ALL : selector.role;
        if (!isKnownRole(role)) {
            throw JsonParams.invalid("unknown role '" + role + "'");
        }
        return selectRoleSlots(access, role, owner);
    }

    private static List<SlotAccess> selectExactSlot(ContainerAccess access, String owner, int slotIndex) {
        List<SlotAccess> out = new ArrayList<SlotAccess>();
        for (SlotAccess slot : safeSlots(access)) {
            if (slot == null) continue;
            if (owner != null && !owner.equals(slot.ownerHandle())) continue;
            if (slot.index() == slotIndex) out.add(slot);
        }
        if (out.isEmpty()) {
            String where = owner == null ? "" : " on owner '" + owner + "'";
            throw JsonParams.invalid("slot " + slotIndex + where + " does not exist on " + access.handle());
        }
        return out;
    }

    private static List<SlotAccess> selectRoleSlots(ContainerAccess access, String role, String owner) {
        List<SlotAccess> out = new ArrayList<SlotAccess>();
        for (SlotAccess slot : safeSlots(access)) {
            if (slot == null) continue;
            if (role != null && !Roles.ALL.equals(role) && !role.equals(slot.role())) continue;
            if (owner != null && !owner.equals(slot.ownerHandle())) continue;
            out.add(slot);
        }
        return out;
    }

    private static void validateOwner(ContainerAccess access, String owner) {
        if (access.parts() != null) {
            for (PartInfo part : access.parts()) {
                if (part != null && owner.equals(part.handle)) return;
            }
        }
        for (SlotAccess slot : safeSlots(access)) {
            if (slot != null && owner.equals(slot.ownerHandle())) return;
        }
        throw JsonParams.invalid("owner '" + owner + "' does not exist on " + access.handle());
    }

    private static boolean isMachineRole(String role) {
        return Roles.INPUT.equals(role) || Roles.OUTPUT.equals(role) || Roles.STORAGE.equals(role);
    }

    /**
     * Core slot-level transfer: moves up to maxCount items accepted by filter from sources to targets. Atomic:
     * simulates first and rolls back all writes if any slot set() throws. Returns the moved count, aggregated moved
     * stacks and remaining insertable capacity of the target selection.
     */
    public static TransferResult moveSlots(List<SlotAccess> sources, List<SlotAccess> targets,
        Predicate<ItemStackData> filter, int maxCount, boolean dryRun) {
        return moveSlotsInternal(sources, targets, filter, maxCount, dryRun, true);
    }

    private static TransferResult moveSlotsInternal(List<SlotAccess> sources, List<SlotAccess> targets,
        Predicate<ItemStackData> filter, int maxCount, boolean dryRun, boolean resolveNbtForFilter) {
        Objects.requireNonNull(sources, "sources");
        Objects.requireNonNull(targets, "targets");
        final Predicate<ItemStackData> predicate = filter == null ? new Predicate<ItemStackData>() {

            @Override
            public boolean test(ItemStackData stack) {
                return true;
            }
        } : filter;
        LinkedHashMap<String, SlotEntry> entries = new LinkedHashMap<String, SlotEntry>();
        List<SlotEntry> sourceEntries = register(entries, sources);
        List<SlotEntry> targetEntries = register(entries, targets);
        Map<SlotEntry, Integer> targetOrdinal = new IdentityHashMap<SlotEntry, Integer>();
        for (int i = 0; i < targetEntries.size(); i++) {
            targetOrdinal.put(targetEntries.get(i), Integer.valueOf(i));
        }
        int limit = Math.max(0, maxCount);
        int totalMoved = 0;
        Map<String, ItemStackData> movedByKey = new HashMap<String, ItemStackData>();
        for (SlotEntry src : sourceEntries) {
            if (totalMoved >= limit) break;
            if (!src.canExtract) continue;
            ItemStackData candidate = src.current;
            if (candidate == null || candidate.count <= 0) continue;
            if (resolveNbtForFilter && candidate.hasNbt && !candidate.hasNbtIdentity()) {
                candidate = resolveIdentity(src);
                if (candidate == null || candidate.count <= 0) continue;
            }
            if (!predicate.test(candidate)) continue;
            Integer ord = targetOrdinal.get(src);
            int allowedTargets = ord == null ? targetEntries.size() : ord.intValue();
            if (allowedTargets <= 0) continue;
            int budget = limit - totalMoved;
            int wanted = Math.min(candidate.count, budget);
            ItemStackData stack = resolveFull(src);
            if (stack == null || stack.count <= 0) continue;
            int take = Math.min(wanted, stack.count);
            if (take <= 0) continue;
            int leftAfterTake = stack.count - take;
            src.current = leftAfterTake <= 0 ? null : stack.withCount(leftAfterTake);
            int remaining = take;
            for (int ti = 0; ti < allowedTargets && remaining > 0; ti++) {
                SlotEntry dst = targetEntries.get(ti);
                if (dst == src) continue;
                if (!dst.canInsert || dst.capacity() <= 0) continue;
                ItemStackData current = dst.current;
                int space;
                if (current == null) space = dst.capacity();
                else {
                    if (!current.item.equals(stack.item) || current.meta != stack.meta) continue;
                    if (current.hasNbt != stack.hasNbt) continue;
                    if (current.hasNbt) {
                        if (!current.hasNbtIdentity()) {
                            current = resolveIdentity(dst);
                            if (current == null) continue;
                        }
                        if (!current.sameItem(stack)) continue;
                        current = resolveFull(dst);
                        if (current == null) continue;
                    }
                    space = dst.capacity() - current.count;
                }
                if (space <= 0) continue;
                int put = Math.min(remaining, space);
                dst.current = current == null ? stack.withCount(put) : current.withCount(current.count + put);
                remaining -= put;
                ItemStacks.add(movedByKey, stack, put);
            }
            int movedThis = take - remaining;
            if (remaining > 0) {
                ItemStackData current = src.current;
                src.current = current == null ? stack.withCount(remaining)
                    : current.withCount(current.count + remaining);
            }
            totalMoved += movedThis;
        }
        List<ItemStackData> movedItems = ItemStacks.sorted(movedByKey.values());
        int capacityLeft = capacityLeft(targetEntries);
        if (!dryRun) {
            List<SlotEntry> changed = changedEntries(entries);
            if (!changed.isEmpty()) applyChanges(changed);
        }
        return new TransferResult(totalMoved, dryRun, movedItems, capacityLeft);
    }

    /**
     * Withdraws exactly count items matching prototype (same item, meta and NBT digest) from the containers in
     * priority order. All-or-nothing: when the containers hold fewer matching extractable items nothing is modified
     * and {@link TeaException} with {@link ErrorCodes#BAD_STATE} is thrown.
     */
    public static List<ItemStackData> withdrawPrototype(ItemStackData prototype, int count,
        List<ContainerAccess> containers) {
        if (prototype == null) throw new IllegalArgumentException("prototype");
        if (count <= 0) throw new IllegalArgumentException("count must be positive");
        if (containers == null) throw new IllegalArgumentException("containers");
        List<SlotAccess> slots = new ArrayList<SlotAccess>();
        for (ContainerAccess container : containers) {
            if (container == null) continue;
            slots.addAll(safeSlots(container));
        }
        return withdrawPrototypeFromSlots(prototype, count, slots);
    }

    /** Same as {@link #withdrawPrototype(ItemStackData, int, List)} over an explicit slot list in priority order. */
    public static List<ItemStackData> withdrawPrototypeFromSlots(ItemStackData prototype, int count,
        List<SlotAccess> slots) {
        if (prototype == null) throw new IllegalArgumentException("prototype");
        if (count <= 0) throw new IllegalArgumentException("count must be positive");
        LinkedHashMap<String, SlotEntry> entries = new LinkedHashMap<String, SlotEntry>();
        List<SlotEntry> candidates = register(entries, slots);
        int remaining = count;
        Map<String, ItemStackData> taken = new LinkedHashMap<String, ItemStackData>();
        for (SlotEntry entry : candidates) {
            if (remaining <= 0) break;
            if (!entry.canExtract) continue;
            ItemStackData current = entry.current;
            if (current == null || current.count <= 0) continue;
            if (!current.item.equals(prototype.item) || current.meta != prototype.meta) continue;
            if (current.hasNbt != prototype.hasNbt) continue;
            if (current.hasNbt) {
                if (current.hasNbtIdentity() == false) {
                    current = resolveIdentity(entry);
                    if (current == null || current.count <= 0) continue;
                }
                if (!current.sameItem(prototype)) continue;
                current = resolveFull(entry);
                if (current == null || current.count <= 0) continue;
            }
            int take = Math.min(remaining, current.count);
            entry.current = take >= current.count ? null : current.withCount(current.count - take);
            remaining -= take;
            ItemStacks.add(taken, current, take);
        }
        if (remaining > 0) {
            throw new TeaException(
                ErrorCodes.BAD_STATE,
                "insufficient " + prototype + ": needed " + count + ", available " + (count - remaining));
        }
        applyChanges(changedEntries(entries));
        return ItemStacks.sorted(taken.values());
    }

    /** Inserts as much of stack as fits into the target container's insertable slots; returns the inserted count. */
    public static int insertIntoContainer(ContainerAccess target, ItemStackData stack, boolean dryRun) {
        if (target == null) throw new IllegalArgumentException("target");
        return insertIntoSlots(safeSlots(target), stack, dryRun);
    }

    /** Inserts as much of stack as fits into the given slots in order; returns the inserted count. Atomic. */
    public static int insertIntoSlots(List<SlotAccess> targets, ItemStackData stack, boolean dryRun) {
        if (stack == null || stack.count <= 0) return 0;
        LinkedHashMap<String, SlotEntry> entries = new LinkedHashMap<String, SlotEntry>();
        List<SlotEntry> targetEntries = register(entries, targets);
        int remaining = stack.count;
        for (SlotEntry entry : targetEntries) {
            if (remaining <= 0) break;
            if (!entry.canInsert || entry.capacity() <= 0) continue;
            ItemStackData current = entry.current;
            int space;
            if (current == null) space = entry.capacity();
            else {
                if (!current.item.equals(stack.item) || current.meta != stack.meta) continue;
                if (current.hasNbt != stack.hasNbt) continue;
                if (current.hasNbt) {
                    if (!current.hasNbtIdentity()) {
                        current = resolveIdentity(entry);
                        if (current == null) continue;
                    }
                    if (!current.sameItem(stack)) continue;
                    current = resolveFull(entry);
                    if (current == null) continue;
                }
                space = entry.capacity() - current.count;
            }
            if (space <= 0) continue;
            int put = Math.min(remaining, space);
            entry.current = current == null ? stack.withCount(put) : current.withCount(current.count + put);
            remaining -= put;
        }
        int inserted = stack.count - remaining;
        if (inserted <= 0) return 0;
        if (!dryRun) applyChanges(changedEntries(entries));
        return inserted;
    }

    private static boolean isMachineKind(String kind) {
        return "machine".equals(kind) || "multiblock".equals(kind)
            || "hatch".equals(kind)
            || "bus".equals(kind)
            || "controller".equals(kind);
    }

    private static List<FluidPortAccess> safeFluidPorts(ContainerAccess access) {
        List<FluidPortAccess> ports = access.fluidPorts();
        return ports == null ? new ArrayList<FluidPortAccess>() : ports;
    }

    private static List<FluidPortEntry> registerFluidEntries(List<FluidPortAccess> ports) {
        List<FluidPortEntry> out = new ArrayList<FluidPortEntry>();
        Set<String> seen = new HashSet<String>();
        if (ports == null) return out;
        for (FluidPortAccess port : ports) {
            if (port == null) continue;
            String key = fluidPortKey(port);
            if (!seen.add(key)) continue;
            out.add(new FluidPortEntry(key, port));
        }
        return out;
    }

    private static String fluidPortKey(FluidPortAccess port) {
        String owner;
        try {
            owner = port.ownerHandle();
        } catch (RuntimeException ex) {
            owner = "";
        }
        int index;
        try {
            index = port.index();
        } catch (RuntimeException ex) {
            index = -1;
        }
        return (owner == null ? "" : owner) + '\u0000' + index;
    }

    private static FluidStackData normalizeFluid(FluidStackData data) {
        if (data == null || data.amount <= 0) return null;
        if (data.fluid == null || data.fluid.isEmpty()) return null;
        return data;
    }

    private static FluidStackData safePortGet(FluidPortAccess port) {
        if (port == null) return null;
        try {
            return normalizeFluid(port.get());
        } catch (RuntimeException ex) {
            return null;
        }
    }

    private static FluidStackData simulateDrain(FluidPortAccess port, int amount) {
        int want = Math.min(amount, Integer.MAX_VALUE);
        if (want <= 0) return null;
        try {
            return normalizeFluid(port.drain(want, true));
        } catch (RuntimeException ex) {
            return null;
        }
    }

    private static int simulateFill(FluidPortAccess port, FluidStackData fluid) {
        if (port == null || fluid == null || fluid.amount <= 0) return 0;
        try {
            int accepted = port.fill(fluid, true);
            return Math.max(0, Math.min(accepted, fluid.amount));
        } catch (RuntimeException ex) {
            return 0;
        }
    }

    private static int tryFillDirect(FluidPortAccess port, FluidStackData fluid) {
        if (port == null || fluid == null || fluid.amount <= 0) return 0;
        try {
            int accepted = port.fill(fluid, false);
            return Math.max(0, Math.min(accepted, fluid.amount));
        } catch (RuntimeException ex) {
            return 0;
        }
    }

    private static List<FluidAlloc> allocateFluid(List<FluidAlloc> plan, int total) {
        List<FluidAlloc> out = new ArrayList<FluidAlloc>();
        int remaining = Math.max(0, total);
        for (FluidAlloc alloc : plan) {
            if (remaining <= 0) break;
            int take = Math.min(alloc.amount, remaining);
            if (take <= 0) continue;
            out.add(new FluidAlloc(alloc.port, take));
            remaining -= take;
        }
        return out;
    }

    private static Map<String, Integer> netFluidDelta(List<FluidAlloc> sourceApply, List<FluidAlloc> targetApply) {
        Map<String, Integer> delta = new HashMap<String, Integer>();
        for (FluidAlloc alloc : sourceApply) {
            String key = fluidPortKey(alloc.port);
            Integer existing = delta.get(key);
            delta.put(key, Integer.valueOf((existing == null ? 0 : existing.intValue()) - alloc.amount));
        }
        for (FluidAlloc alloc : targetApply) {
            String key = fluidPortKey(alloc.port);
            Integer existing = delta.get(key);
            delta.put(key, Integer.valueOf((existing == null ? 0 : existing.intValue()) + alloc.amount));
        }
        return delta;
    }

    private static int fluidCapacityLeft(List<FluidPortEntry> targetEntries, Map<String, Integer> delta) {
        long total = 0L;
        for (FluidPortEntry entry : targetEntries) {
            if (!entry.canInsert) continue;
            int cap = entry.capacity();
            if (cap <= 0) continue;
            int current = entry.initial == null ? 0 : Math.max(0, entry.initial.amount);
            if (delta != null) {
                Integer change = delta.get(entry.key);
                if (change != null) current += change.intValue();
                if (current < 0) current = 0;
            }
            long free = Math.max(0L, (long) cap - current);
            total += free;
            if (total >= Integer.MAX_VALUE) return Integer.MAX_VALUE;
        }
        return (int) total;
    }

    private static int liveFluidCapacityLeft(List<FluidPortEntry> targetEntries) {
        long total = 0L;
        for (FluidPortEntry entry : targetEntries) {
            if (!entry.canInsert) continue;
            int cap = entry.capacity();
            if (cap <= 0) continue;
            FluidStackData live = safePortGet(entry.port);
            int current = live == null ? 0 : Math.max(0, live.amount);
            long free = Math.max(0L, (long) cap - current);
            total += free;
            if (total >= Integer.MAX_VALUE) return Integer.MAX_VALUE;
        }
        return (int) total;
    }

    private static int refundedAmount(Map<String, Integer> refunded, String key) {
        Integer value = refunded.get(key);
        return value == null ? 0 : value.intValue();
    }

    private static FluidTransferResult applyFluidTransfer(FluidStackData chosen, List<FluidAlloc> sourceApply,
        List<FluidAlloc> targetApply, List<FluidPortEntry> targetEntries) {
        List<FluidApply> drained = new ArrayList<FluidApply>();
        List<FluidApply> filled = new ArrayList<FluidApply>();
        Map<String, Integer> refunded = new HashMap<String, Integer>();
        try {
            for (FluidAlloc alloc : sourceApply) {
                if (alloc.amount <= 0) continue;
                FluidStackData out;
                try {
                    out = normalizeFluid(alloc.port.drain(alloc.amount, false));
                } catch (RuntimeException ex) {
                    throw new FluidApplyFailure(ex);
                }
                if (out == null || out.amount <= 0) continue;
                if (!out.sameFluid(chosen)) {
                    tryFillDirect(alloc.port, out);
                    throw new FluidApplyFailure(
                        new IllegalStateException("fluid port drained " + out.fluid + " while moving " + chosen.fluid));
                }
                int actual = Math.min(out.amount, alloc.amount);
                if (out.amount > actual) tryFillDirect(alloc.port, out.withAmount(out.amount - actual));
                if (actual > 0) {
                    String key = fluidPortKey(alloc.port);
                    drained.add(new FluidApply(alloc.port, key, actual));
                }
            }
            int remaining = 0;
            for (FluidApply apply : drained) remaining += apply.amount;
            int totalDrained = remaining;
            int totalRefunded = 0;
            for (FluidAlloc alloc : targetApply) {
                if (remaining <= 0) break;
                if (alloc.amount <= 0) continue;
                int want = Math.min(alloc.amount, remaining);
                if (want <= 0) continue;
                int accepted;
                try {
                    accepted = alloc.port.fill(chosen.withAmount(want), false);
                } catch (RuntimeException ex) {
                    throw new FluidApplyFailure(ex);
                }
                accepted = Math.max(0, Math.min(accepted, want));
                if (accepted > 0) {
                    filled.add(new FluidApply(alloc.port, fluidPortKey(alloc.port), accepted));
                    remaining -= accepted;
                }
            }
            if (remaining > 0) {
                for (int i = drained.size() - 1; i >= 0 && remaining > 0; i--) {
                    FluidApply source = drained.get(i);
                    int available = source.amount - refundedAmount(refunded, source.key);
                    if (available <= 0) continue;
                    int want = Math.min(available, remaining);
                    int accepted;
                    try {
                        accepted = source.port.fill(chosen.withAmount(want), false);
                    } catch (RuntimeException ex) {
                        throw new FluidApplyFailure(ex);
                    }
                    accepted = Math.max(0, Math.min(accepted, want));
                    if (accepted > 0) {
                        refunded.put(source.key, Integer.valueOf(refundedAmount(refunded, source.key) + accepted));
                        totalRefunded += accepted;
                        remaining -= accepted;
                    }
                }
            }
            if (remaining > 0) {
                throw new FluidApplyFailure(
                    new TeaException(
                        ErrorCodes.INTERNAL,
                        "fluid transfer could not place or restore " + remaining + " mB of " + chosen.fluid));
            }
            int movedActual = totalDrained - totalRefunded;
            return new FluidTransferResult(
                movedActual,
                false,
                chosen.withAmount(movedActual),
                liveFluidCapacityLeft(targetEntries));
        } catch (RuntimeException failure) {
            Throwable cause = failure instanceof FluidApplyFailure && failure.getCause() != null ? failure.getCause()
                : failure;
            RuntimeException rollbackFailure = rollbackFluid(drained, filled, refunded, chosen);
            String note = rollbackFailure == null ? " (rolled back)"
                : " (rollback incomplete: " + rollbackFailure.getMessage() + ")";
            if (cause instanceof TeaException) {
                TeaException be = (TeaException) cause;
                throw new TeaException(be.code, be.getMessage() + note, be);
            }
            String message = cause.getMessage() == null ? cause.toString() : cause.getMessage();
            throw new TeaException(ErrorCodes.INTERNAL, "fluid transfer failed: " + message + note, cause);
        }
    }

    private static RuntimeException rollbackFluid(List<FluidApply> drained, List<FluidApply> filled,
        Map<String, Integer> refunded, FluidStackData chosen) {
        RuntimeException firstFailure = null;
        for (int i = filled.size() - 1; i >= 0; i--) {
            FluidApply apply = filled.get(i);
            try {
                FluidStackData back = normalizeFluid(apply.port.drain(apply.amount, false));
                if (back == null || back.amount < apply.amount || !back.sameFluid(chosen)) {
                    if (firstFailure == null) {
                        firstFailure = new IllegalStateException(
                            "could not drain back " + apply.amount + " mB of " + chosen.fluid);
                    }
                }
            } catch (RuntimeException ex) {
                if (firstFailure == null) firstFailure = ex;
            }
        }
        for (int i = drained.size() - 1; i >= 0; i--) {
            FluidApply apply = drained.get(i);
            int restore = apply.amount - refundedAmount(refunded, apply.key);
            if (restore <= 0) continue;
            try {
                int accepted = apply.port.fill(chosen.withAmount(restore), false);
                if (accepted < restore) {
                    if (firstFailure == null) {
                        firstFailure = new IllegalStateException(
                            "could not restore " + (restore - accepted) + " mB of " + chosen.fluid);
                    }
                }
            } catch (RuntimeException ex) {
                if (firstFailure == null) firstFailure = ex;
            }
        }
        return firstFailure;
    }

    private static boolean isKnownRole(String role) {
        return Roles.ALL.equals(role) || Roles.INPUT.equals(role)
            || Roles.OUTPUT.equals(role)
            || Roles.STORAGE.equals(role)
            || Roles.OTHER.equals(role);
    }

    private static List<SlotAccess> safeSlots(ContainerAccess access) {
        List<SlotAccess> slots = access.slots();
        return slots == null ? new ArrayList<SlotAccess>() : slots;
    }

    private static String slotKey(SlotAccess slot) {
        String owner = slot.ownerHandle();
        return (owner == null ? "" : owner) + '\u0000' + slot.index();
    }

    /**
     * Builds the shared working copy for the given slots, deduplicating by (owner handle, index) so the same
     * physical slot reached through two selectors shares one working state.
     */
    private static List<SlotEntry> register(LinkedHashMap<String, SlotEntry> entries, List<SlotAccess> slots) {
        List<SlotEntry> out = new ArrayList<SlotEntry>();
        if (slots == null) return out;
        Set<String> seen = new HashSet<String>();
        for (SlotAccess slot : slots) {
            if (slot == null) continue;
            String key = slotKey(slot);
            SlotEntry entry = entries.get(key);
            if (entry == null) {
                entry = new SlotEntry(key, slot);
                entries.put(key, entry);
            }
            if (seen.add(key)) out.add(entry);
        }
        return out;
    }

    private static List<SlotEntry> changedEntries(LinkedHashMap<String, SlotEntry> entries) {
        List<SlotEntry> changed = new ArrayList<SlotEntry>();
        for (SlotEntry entry : entries.values()) {
            if (!sameStack(entry.initial, entry.current)) changed.add(entry);
        }
        return changed;
    }

    private static boolean sameStack(ItemStackData a, ItemStackData b) {
        if (a == b) return true;
        if (a == null || b == null) return false;
        return a.count == b.count && a.sameItem(b);
    }

    private static int capacityLeft(List<SlotEntry> targetEntries) {
        long total = 0;
        for (SlotEntry entry : targetEntries) {
            if (!entry.canInsert) continue;
            int cap = Math.max(0, entry.capacity());
            long free = entry.current == null ? cap : Math.max(0, cap - entry.current.count);
            total += free;
            if (total >= Integer.MAX_VALUE) return Integer.MAX_VALUE;
        }
        return (int) total;
    }

    /** Writes changed entries; on the first failure restores the failed slot and every already written slot. */
    private static void applyChanges(List<SlotEntry> changed) {
        List<SlotEntry> applied = new ArrayList<SlotEntry>();
        for (SlotEntry entry : changed) {
            try {
                entry.slot.set(entry.current);
                applied.add(entry);
            } catch (RuntimeException failure) {
                RuntimeException rollbackFailure = null;
                try {
                    entry.slot.set(entry.initial);
                } catch (RuntimeException ex) {
                    rollbackFailure = ex;
                }
                for (int i = applied.size() - 1; i >= 0; i--) {
                    SlotEntry done = applied.get(i);
                    try {
                        done.slot.set(done.initial);
                    } catch (RuntimeException ex) {
                        if (rollbackFailure == null) rollbackFailure = ex;
                    }
                }
                String note = rollbackFailure == null ? " (rolled back)"
                    : " (rollback incomplete: " + rollbackFailure.getMessage() + ")";
                if (failure instanceof TeaException) {
                    TeaException be = (TeaException) failure;
                    throw new TeaException(be.code, be.getMessage() + note, failure);
                }
                throw new TeaException(
                    ErrorCodes.INTERNAL,
                    "slot write failed: " + failure.getMessage() + note,
                    failure);
            }
        }
    }

    private static final class SlotEntry {

        final String key;
        final SlotAccess slot;
        private int capacity = -1;
        final boolean canInsert;
        final boolean canExtract;
        ItemStackData initial;
        ItemStackData current;

        SlotEntry(String key, SlotAccess slot) {
            this.key = key;
            this.slot = slot;
            this.canInsert = slot.canInsert();
            this.canExtract = slot.canExtract();
            ItemStackData stack = slot.peek();
            this.initial = stack == null || stack.count <= 0 ? null : stack;
            this.current = this.initial;
        }

        int capacity() {
            if (capacity < 0) capacity = Math.max(0, slot.capacity());
            return capacity;
        }
    }

    private static ItemStackData resolveIdentity(SlotEntry entry) {
        ItemStackData data = entry.current;
        if (data == null) return null;
        if (!data.hasNbt || data.hasNbtIdentity()) return data;
        ItemStackData resolved = entry.slot.get(false);
        if (resolved == null || resolved.count <= 0) resolved = null;
        replaceCurrent(entry, resolved);
        return resolved;
    }

    private static ItemStackData resolveFull(SlotEntry entry) {
        ItemStackData data = entry.current;
        if (data == null) return null;
        if (!data.hasNbt || data.hasNbtJson()) return data;
        ItemStackData resolved = entry.slot.get();
        if (resolved == null || resolved.count <= 0) resolved = null;
        replaceCurrent(entry, resolved);
        return resolved;
    }

    private static void replaceCurrent(SlotEntry entry, ItemStackData data) {
        if (entry.current == entry.initial) {
            entry.initial = data;
        }
        entry.current = data;
    }

    private static final class FluidPortEntry {

        final String key;
        final FluidPortAccess port;
        private int capacity = -1;
        final boolean canInsert;
        final boolean canExtract;
        final FluidStackData initial;

        FluidPortEntry(String key, FluidPortAccess port) {
            this.key = key;
            this.port = port;
            boolean insert;
            try {
                insert = port.canInsert();
            } catch (RuntimeException ex) {
                insert = false;
            }
            this.canInsert = insert;
            boolean extract;
            try {
                extract = port.canExtract();
            } catch (RuntimeException ex) {
                extract = false;
            }
            this.canExtract = extract;
            this.initial = safePortGet(port);
        }

        int capacity() {
            if (capacity < 0) {
                int cap;
                try {
                    cap = port.capacity();
                } catch (RuntimeException ex) {
                    cap = 0;
                }
                capacity = Math.max(0, cap);
            }
            return capacity;
        }
    }

    private static final class FluidAlloc {

        final FluidPortAccess port;
        final int amount;

        FluidAlloc(FluidPortAccess port, int amount) {
            this.port = port;
            this.amount = amount;
        }
    }

    private static final class FluidApply {

        final FluidPortAccess port;
        final String key;
        final int amount;

        FluidApply(FluidPortAccess port, String key, int amount) {
            this.port = port;
            this.key = key;
            this.amount = amount;
        }
    }

    private static final class FluidApplyFailure extends RuntimeException {

        FluidApplyFailure(Throwable cause) {
            super(cause);
        }
    }
}
