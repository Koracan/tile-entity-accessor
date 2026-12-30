package com.koracan.tea.craft;

import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import com.koracan.tea.model.ContainerAccess;
import com.koracan.tea.model.ContainerRef;
import com.koracan.tea.model.ItemStackData;
import com.koracan.tea.model.MachineState;
import com.koracan.tea.model.Roles;
import com.koracan.tea.model.SlotAccess;
import com.koracan.tea.model.WorldGateway;

/**
 * Slot level stock transactions shared by the job engine: eligible stock slot selection, all-or-nothing withdrawals
 * and simulated (optionally all-or-nothing) insertions respecting canInsert/canExtract and slot capacity.
 */
final class StockAccess {

    private StockAccess() {}

    static final class SlotRef {

        final ContainerAccess container;
        final SlotAccess slot;

        SlotRef(ContainerAccess container, SlotAccess slot) {
            this.container = container;
            this.slot = slot;
        }
    }

    static final class StockView {

        final List<SlotRef> slots;
        final StockSnapshot snapshot;

        StockView(List<SlotRef> slots, StockSnapshot snapshot) {
            this.slots = slots;
            this.snapshot = snapshot;
        }
    }

    /** Priority ordered eligible withdrawal slots: plain containers, idle machine outputs, idle machine inputs. */
    static List<SlotRef> eligibleSlots(WorldGateway gateway) {
        List<SlotRef> plain = new ArrayList<SlotRef>();
        List<SlotRef> machineOut = new ArrayList<SlotRef>();
        List<SlotRef> machineIn = new ArrayList<SlotRef>();
        if (gateway == null) return plain;
        List<ContainerRef> refs = gateway.listLoaded();
        if (refs == null) return plain;
        for (ContainerRef ref : refs) {
            if (ref == null) continue;
            Optional<ContainerAccess> opt = gateway.openIfPresent(ref.handle);
            if (opt == null || !opt.isPresent()) continue;
            ContainerAccess container = opt.get();
            if (container == null) continue;
            MachineState machine = container.machine();
            boolean isMachine = ref.isMachine() || machine != null;
            List<SlotAccess> slots = container.slots();
            if (slots == null) continue;
            if (!isMachine) {
                for (SlotAccess slot : slots) {
                    if (slot != null && slot.canExtract()) plain.add(new SlotRef(container, slot));
                }
                continue;
            }
            // Never withdraw from running machines; unknown machine state is also skipped.
            if (machine == null || machine.running) continue;
            for (SlotAccess slot : slots) {
                if (slot == null || !slot.canExtract()) continue;
                String role = slot.role();
                if (Roles.OUTPUT.equals(role)) {
                    machineOut.add(new SlotRef(container, slot));
                } else if (Roles.INPUT.equals(role)) {
                    machineIn.add(new SlotRef(container, slot));
                }
            }
        }
        List<SlotRef> out = new ArrayList<SlotRef>(plain.size() + machineOut.size() + machineIn.size());
        out.addAll(plain);
        out.addAll(machineOut);
        out.addAll(machineIn);
        return out;
    }

    static StockView scan(WorldGateway gateway) {
        List<SlotRef> slots = eligibleSlots(gateway);
        StockSnapshot snapshot = new StockSnapshot();
        for (SlotRef ref : slots) {
            ItemStackData current = ref.slot.get(false);
            if (current != null) snapshot.add(current);
        }
        return new StockView(slots, snapshot);
    }

    static StockSnapshot buildStockSnapshot(WorldGateway gateway) {
        StockSnapshot snapshot = new StockSnapshot();
        for (SlotRef ref : eligibleSlots(gateway)) {
            ItemStackData current = ref.slot.get(false);
            if (current != null) snapshot.add(current);
        }
        return snapshot;
    }

    /**
     * All-or-nothing withdrawal of the given concrete stacks from the ordered eligible slots. Either every requested
     * amount is removed (and applied to slots) or nothing is written.
     */
    static boolean withdraw(List<SlotRef> slots, List<ItemStackData> needs) {
        return withdrawDetailed(slots, needs) != null;
    }

    /** Same as {@link #withdraw}, returning the concrete withdrawn stacks (full NBT) or null on failure. */
    static List<ItemStackData> withdrawDetailed(List<SlotRef> slots, List<ItemStackData> needs) {
        if (needs == null || needs.isEmpty()) return new ArrayList<ItemStackData>();
        if (slots == null) return null;
        LinkedHashMap<String, ItemStackData> required = new LinkedHashMap<String, ItemStackData>();
        for (ItemStackData need : needs) {
            if (need == null || need.count <= 0) continue;
            String key = StockSnapshot.keyOf(need);
            ItemStackData existing = required.get(key);
            if (existing == null) {
                required.put(key, need);
            } else {
                long total = (long) existing.count + need.count;
                int count = total > Integer.MAX_VALUE ? Integer.MAX_VALUE : (int) total;
                required.put(key, existing.withCount(count));
            }
        }
        if (required.isEmpty()) return new ArrayList<ItemStackData>();

        Map<SlotAccess, ItemStackData> working = new IdentityHashMap<SlotAccess, ItemStackData>();
        Set<SlotAccess> touched = Collections.newSetFromMap(new IdentityHashMap<SlotAccess, Boolean>());
        List<SlotAccess> touchedOrder = new ArrayList<SlotAccess>();
        LinkedHashMap<String, ItemStackData> taken = new LinkedHashMap<String, ItemStackData>();
        // Read every candidate slot's lightweight view once so repeated needs do not re-read or re-convert NBT.
        for (SlotRef ref : slots) {
            SlotAccess slot = ref.slot;
            if (slot == null || !slot.canExtract() || working.containsKey(slot)) continue;
            ItemStackData light = slot.peek();
            working.put(slot, light == null || light.count <= 0 ? null : light);
        }

        for (ItemStackData need : required.values()) {
            int remaining = need.count;
            for (SlotRef ref : slots) {
                if (remaining <= 0) break;
                SlotAccess slot = ref.slot;
                if (slot == null || !slot.canExtract()) continue;
                ItemStackData current = working.get(slot);
                if (current == null || current.count <= 0) continue;
                if (!current.item.equals(need.item) || current.meta != need.meta) continue;
                if (current.hasNbt != need.hasNbt) continue;
                if (current.hasNbt) {
                    if (!current.hasNbtJson()) {
                        ItemStackData full = slot.get();
                        current = full == null || full.count <= 0 ? null : full;
                        working.put(slot, current);
                        if (current == null) continue;
                    }
                    if (!current.sameItem(need)) continue;
                }
                int take = Math.min(remaining, current.count);
                if (take <= 0) continue;
                String key = StockSnapshot.keyOf(current);
                ItemStackData existingTaken = taken.get(key);
                if (existingTaken == null) {
                    taken.put(key, current.withCount(take));
                } else {
                    long total = (long) existingTaken.count + take;
                    taken
                        .put(key, existingTaken.withCount(total > Integer.MAX_VALUE ? Integer.MAX_VALUE : (int) total));
                }
                int left = current.count - take;
                if (!touched.contains(slot)) {
                    touched.add(slot);
                    touchedOrder.add(slot);
                }
                working.put(slot, left <= 0 ? null : current.withCount(left));
                remaining -= take;
            }
            if (remaining > 0) return null;
        }
        for (SlotAccess slot : touchedOrder) {
            slot.set(working.get(slot));
        }
        return new ArrayList<ItemStackData>(taken.values());
    }

    /** Result of simulating an insertion into a set of slots. */
    static final class InsertPlan {

        final List<ItemStackData> remaining;
        private final List<SlotAccess> slots;
        private final List<ItemStackData> after;

        InsertPlan(List<ItemStackData> remaining, List<SlotAccess> slots, List<ItemStackData> after) {
            this.remaining = remaining;
            this.slots = slots;
            this.after = after;
        }

        boolean allFit() {
            return remaining.isEmpty();
        }

        void apply() {
            for (int i = 0; i < slots.size(); i++) {
                slots.get(i)
                    .set(after.get(i));
            }
        }
    }

    /**
     * Simulates inserting the stacks into targetSlots (merging same items first, then filling empty slots). Does not
     * write until {@link InsertPlan#apply()}. Uninserted amounts are returned in remaining.
     */
    static InsertPlan planInsert(List<SlotAccess> targetSlots, List<ItemStackData> stacks) {
        List<SlotAccess> usable = new ArrayList<SlotAccess>();
        Map<SlotAccess, ItemStackData> working = new IdentityHashMap<SlotAccess, ItemStackData>();
        Map<SlotAccess, Integer> capacities = new IdentityHashMap<SlotAccess, Integer>();
        if (targetSlots != null) {
            for (SlotAccess slot : targetSlots) {
                if (slot == null || !slot.canInsert()) continue;
                usable.add(slot);
                ItemStackData light = slot.peek();
                working.put(slot, light == null || light.count <= 0 ? null : light);
                capacities.put(slot, Integer.valueOf(Math.max(0, slot.capacity())));
            }
        }
        Set<SlotAccess> modified = Collections.newSetFromMap(new IdentityHashMap<SlotAccess, Boolean>());
        List<SlotAccess> touchedOrder = new ArrayList<SlotAccess>();
        List<ItemStackData> remaining = new ArrayList<ItemStackData>();

        if (stacks != null) {
            for (ItemStackData input : stacks) {
                if (input == null || input.count <= 0) continue;
                int rem = input.count;
                // Pass 1: merge into existing matching stacks.
                for (SlotAccess slot : usable) {
                    if (rem <= 0) break;
                    ItemStackData current = working.get(slot);
                    if (current == null) continue;
                    if (!current.item.equals(input.item) || current.meta != input.meta) continue;
                    if (current.hasNbt != input.hasNbt) continue;
                    if (current.hasNbt) {
                        if (!current.hasNbtJson()) {
                            ItemStackData full = slot.get();
                            current = full == null || full.count <= 0 ? null : full;
                            working.put(slot, current);
                            if (current == null) continue;
                        }
                        if (!current.sameItem(input)) continue;
                    }
                    int capacity = capacities.get(slot)
                        .intValue();
                    if (capacity <= current.count) continue;
                    int add = Math.min(rem, capacity - current.count);
                    if (add <= 0) continue;
                    working.put(slot, current.withCount(current.count + add));
                    markModified(slot, modified, touchedOrder);
                    rem -= add;
                }
                // Pass 2: fill empty slots.
                for (SlotAccess slot : usable) {
                    if (rem <= 0) break;
                    ItemStackData current = working.get(slot);
                    if (current != null) continue;
                    int capacity = capacities.get(slot)
                        .intValue();
                    if (capacity <= 0) continue;
                    int add = Math.min(rem, capacity);
                    if (add <= 0) continue;
                    working.put(slot, input.withCount(add));
                    markModified(slot, modified, touchedOrder);
                    rem -= add;
                }
                if (rem > 0) remaining.add(input.withCount(rem));
            }
        }

        List<ItemStackData> after = new ArrayList<ItemStackData>(touchedOrder.size());
        for (SlotAccess slot : touchedOrder) after.add(working.get(slot));
        return new InsertPlan(remaining, touchedOrder, after);
    }

    private static void markModified(SlotAccess slot, Set<SlotAccess> modified, List<SlotAccess> touchedOrder) {
        if (modified.add(slot)) touchedOrder.add(slot);
    }

    /** Plain containers (chest/container) in gateway listing order. */
    static List<ContainerAccess> plainContainers(WorldGateway gateway) {
        return plainContainers(gateway, null);
    }

    /** Plain containers in gateway listing order, excluding one handle before it is opened. */
    static List<ContainerAccess> plainContainers(WorldGateway gateway, String excludeHandle) {
        List<ContainerAccess> out = new ArrayList<ContainerAccess>();
        if (gateway == null) return out;
        List<ContainerRef> refs = gateway.listLoaded();
        if (refs == null) return out;
        for (ContainerRef ref : refs) {
            if (ref == null || ref.isMachine()) continue;
            if (excludeHandle != null && excludeHandle.equals(ref.handle)) continue;
            Optional<ContainerAccess> opt = gateway.openIfPresent(ref.handle);
            if (opt == null || !opt.isPresent()) continue;
            ContainerAccess container = opt.get();
            if (container == null || container.machine() != null) continue;
            out.add(container);
        }
        return out;
    }

    /** Destination slots, optionally restricted to a slot index. canInsert is checked by planInsert. */
    static List<SlotAccess> destinationSlots(ContainerAccess container, Integer slotIndex) {
        List<SlotAccess> out = new ArrayList<SlotAccess>();
        if (container == null) return out;
        List<SlotAccess> slots = container.slots();
        if (slots == null) return out;
        for (SlotAccess slot : slots) {
            if (slot == null) continue;
            if (slotIndex == null || slot.index() == slotIndex.intValue()) out.add(slot);
        }
        return out;
    }

    /** Returns the stacks in {@code before} that are no longer present in {@code after}, by identity difference. */
    static List<ItemStackData> subtract(List<ItemStackData> before, List<ItemStackData> after) {
        LinkedHashMap<String, Integer> afterCounts = new LinkedHashMap<String, Integer>();
        if (after != null) {
            for (ItemStackData s : after) {
                if (s == null || s.count <= 0) continue;
                String key = StockSnapshot.keyOf(s);
                Integer c = afterCounts.get(key);
                afterCounts.put(key, c == null ? s.count : c + s.count);
            }
        }
        LinkedHashMap<String, ItemStackData> removed = new LinkedHashMap<String, ItemStackData>();
        if (before != null) {
            for (ItemStackData s : before) {
                if (s == null || s.count <= 0) continue;
                String key = StockSnapshot.keyOf(s);
                int avail = afterCounts.containsKey(key) ? afterCounts.get(key) : 0;
                int take = Math.min(avail, s.count);
                if (take > 0) afterCounts.put(key, avail - take);
                int removedCount = s.count - take;
                if (removedCount <= 0) continue;
                ItemStackData existing = removed.get(key);
                if (existing == null) {
                    removed.put(key, s.withCount(removedCount));
                } else {
                    long total = (long) existing.count + removedCount;
                    removed.put(key, existing.withCount(total > Integer.MAX_VALUE ? Integer.MAX_VALUE : (int) total));
                }
            }
        }
        return new ArrayList<ItemStackData>(removed.values());
    }
}
