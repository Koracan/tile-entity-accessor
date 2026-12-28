package com.koracan.bea.core;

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

import com.koracan.bea.model.BeaException;
import com.koracan.bea.model.ContainerAccess;
import com.koracan.bea.model.ErrorCodes;
import com.koracan.bea.model.ItemQuery;
import com.koracan.bea.model.ItemStackData;
import com.koracan.bea.model.Roles;
import com.koracan.bea.model.SlotAccess;
import com.koracan.bea.model.WorldGateway;

/**
 * Slot level transfer logic. All changes are simulated on an in-memory working copy first; when the write phase fails
 * every slot already written is restored from the snapshot taken before the first write. When source and target
 * overlap (same container), a source slot only moves items into target slots that precede it in the target order,
 * which compacts stacks into earlier slots and makes whole-container self transfers a safe no-op for full stacks.
 */
public final class TransferService {

    private final WorldGateway gateway;

    public TransferService(WorldGateway gateway) {
        this.gateway = Objects.requireNonNull(gateway, "gateway");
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
        final String query = itemQuery;
        return moveSlots(sources, targets, new Predicate<ItemStackData>() {

            @Override
            public boolean test(ItemStackData stack) {
                return ItemQuery.matches(stack, query);
            }
        }, maxCount, dryRun);
    }

    /**
     * Resolves a selector against a container. Plain containers accept an explicit slot index or a role (default
     * {@code all}); machines and physical machine parts require role {@code input} or {@code output} and reject
     * explicit slot indices.
     */
    public static List<SlotAccess> selectSlots(ContainerAccess access, SlotSelector selector) {
        if (access == null) throw new IllegalArgumentException("access");
        if (selector == null) throw new IllegalArgumentException("selector");
        if (isMachineKind(access.kind())) {
            if (selector.slot != null) {
                throw JsonParams
                    .invalid("explicit slot selection is not supported for machines; use role 'input' or 'output'");
            }
            String role = selector.role;
            if (role == null || role.isEmpty()) {
                throw JsonParams.invalid("role is required for machines ('input' or 'output')");
            }
            if (!Roles.INPUT.equals(role) && !Roles.OUTPUT.equals(role)) {
                throw JsonParams.invalid("role for machines must be 'input' or 'output', got '" + role + "'");
            }
            List<SlotAccess> slots = access.slotsByRole(role);
            return slots == null ? new ArrayList<SlotAccess>() : new ArrayList<SlotAccess>(slots);
        }
        if (selector.slot != null) {
            List<SlotAccess> out = new ArrayList<SlotAccess>();
            for (SlotAccess slot : safeSlots(access)) {
                if (slot.index() == selector.slot.intValue()) out.add(slot);
            }
            if (out.isEmpty()) {
                throw JsonParams.invalid("slot " + selector.slot + " does not exist on " + access.handle());
            }
            return out;
        }
        String role = selector.role == null || selector.role.isEmpty() ? Roles.ALL : selector.role;
        if (!isKnownRole(role)) {
            throw JsonParams.invalid("unknown role '" + role + "'");
        }
        List<SlotAccess> slots = access.slotsByRole(role);
        return slots == null ? new ArrayList<SlotAccess>() : new ArrayList<SlotAccess>(slots);
    }

    /**
     * Core slot-level transfer: moves up to maxCount items accepted by filter from sources to targets. Atomic:
     * simulates first and rolls back all writes if any slot set() throws. Returns the moved count, aggregated moved
     * stacks and remaining insertable capacity of the target selection.
     */
    public static TransferResult moveSlots(List<SlotAccess> sources, List<SlotAccess> targets,
        Predicate<ItemStackData> filter, int maxCount, boolean dryRun) {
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
            ItemStackData original = src.initial;
            if (original == null || original.count <= 0) continue;
            if (!predicate.test(original)) continue;
            Integer ord = targetOrdinal.get(src);
            int allowedTargets = ord == null ? targetEntries.size() : ord.intValue();
            if (allowedTargets <= 0) continue;
            int budget = limit - totalMoved;
            int wanted = Math.min(original.count, budget);
            ItemStackData stack = src.current;
            if (stack == null || stack.count <= 0) continue;
            int take = Math.min(wanted, stack.count);
            if (take <= 0) continue;
            int leftAfterTake = stack.count - take;
            src.current = leftAfterTake <= 0 ? null : stack.withCount(leftAfterTake);
            int remaining = take;
            for (int ti = 0; ti < allowedTargets && remaining > 0; ti++) {
                SlotEntry dst = targetEntries.get(ti);
                if (dst == src) continue;
                if (!dst.canInsert || dst.capacity <= 0) continue;
                ItemStackData current = dst.current;
                int space;
                if (current == null) space = dst.capacity;
                else if (current.sameItem(stack)) space = dst.capacity - current.count;
                else continue;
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
     * and {@link BeaException} with {@link ErrorCodes#BAD_STATE} is thrown.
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
            if (current == null || current.count <= 0 || !current.sameItem(prototype)) continue;
            int take = Math.min(remaining, current.count);
            entry.current = take >= current.count ? null : current.withCount(current.count - take);
            remaining -= take;
            ItemStacks.add(taken, current, take);
        }
        if (remaining > 0) {
            throw new BeaException(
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
            if (!entry.canInsert || entry.capacity <= 0) continue;
            ItemStackData current = entry.current;
            int space;
            if (current == null) space = entry.capacity;
            else if (current.sameItem(stack)) space = entry.capacity - current.count;
            else continue;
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
            int cap = Math.max(0, entry.capacity);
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
                if (failure instanceof BeaException) {
                    BeaException be = (BeaException) failure;
                    throw new BeaException(be.code, be.getMessage() + note, failure);
                }
                throw new BeaException(
                    ErrorCodes.INTERNAL,
                    "slot write failed: " + failure.getMessage() + note,
                    failure);
            }
        }
    }

    private static final class SlotEntry {

        final String key;
        final SlotAccess slot;
        final int capacity;
        final boolean canInsert;
        final boolean canExtract;
        final ItemStackData initial;
        ItemStackData current;

        SlotEntry(String key, SlotAccess slot) {
            this.key = key;
            this.slot = slot;
            this.capacity = slot.capacity();
            this.canInsert = slot.canInsert();
            this.canExtract = slot.canExtract();
            ItemStackData stack = slot.get();
            this.initial = stack == null || stack.count <= 0 ? null : stack;
            this.current = this.initial;
        }
    }
}
