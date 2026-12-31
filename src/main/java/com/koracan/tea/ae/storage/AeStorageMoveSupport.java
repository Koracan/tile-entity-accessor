package com.koracan.tea.ae.storage;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import com.koracan.tea.TeaMod;
import com.koracan.tea.ae.AeResourceViews;
import com.koracan.tea.ae.AeStoredResource;
import com.koracan.tea.model.ContainerAccess;
import com.koracan.tea.model.ErrorCodes;
import com.koracan.tea.model.FluidPortAccess;
import com.koracan.tea.model.FluidStackData;
import com.koracan.tea.model.ItemStackData;
import com.koracan.tea.model.Roles;
import com.koracan.tea.model.SlotAccess;
import com.koracan.tea.model.TeaException;
import com.koracan.tea.world.WriteTransaction;
import com.koracan.tea.world.WriteTransactionException;

final class AeStorageMoveSupport {

    private AeStorageMoveSupport() {}

    static StorageMoveResult result(long moved, boolean dryRun) {
        return new StorageMoveResult(moved, dryRun);
    }

    static void applySlotWrite(WriteTransaction tx, String description, final SlotAccess slot,
        final ItemStackData target, final ItemStackData initial) {
        tx.apply(description, () -> {
            try {
                slot.set(target);
            } catch (RuntimeException failure) {
                try {
                    slot.set(initial);
                } catch (RuntimeException e) {
                    TeaMod.LOG.warn("storage move: failed to restore slot after failed write", e);
                }
                throw failure;
            }
        }, () -> slot.set(initial));
    }

    static List<SlotAccess> dedupeSlots(List<SlotAccess> slots) {
        List<SlotAccess> out = new ArrayList<SlotAccess>();
        if (slots == null) return out;
        Map<String, SlotAccess> seen = new LinkedHashMap<String, SlotAccess>();
        for (SlotAccess slot : slots) {
            if (slot == null) continue;
            String key = slotKey(slot);
            if (seen.containsKey(key)) continue;
            seen.put(key, slot);
            out.add(slot);
        }
        return out;
    }

    static List<FluidPortAccess> dedupeFluidPorts(List<FluidPortAccess> ports) {
        List<FluidPortAccess> out = new ArrayList<FluidPortAccess>();
        if (ports == null) return out;
        Map<String, FluidPortAccess> seen = new LinkedHashMap<String, FluidPortAccess>();
        for (FluidPortAccess port : ports) {
            if (port == null) continue;
            String key = fluidPortKey(port);
            if (seen.containsKey(key)) continue;
            seen.put(key, port);
            out.add(port);
        }
        return out;
    }

    private static String slotKey(SlotAccess slot) {
        String owner;
        try {
            owner = slot.ownerHandle();
        } catch (RuntimeException ex) {
            owner = "";
        }
        int index;
        try {
            index = slot.index();
        } catch (RuntimeException ex) {
            index = -1;
        }
        return (owner == null ? "" : owner) + '\u0000' + index;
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

    static boolean canInsert(SlotAccess slot) {
        try {
            return slot.canInsert();
        } catch (RuntimeException ex) {
            return false;
        }
    }

    static boolean canExtract(SlotAccess slot) {
        try {
            return slot.canExtract();
        } catch (RuntimeException ex) {
            return false;
        }
    }

    static boolean canInsert(FluidPortAccess port) {
        try {
            return port.canInsert();
        } catch (RuntimeException ex) {
            return false;
        }
    }

    static boolean canExtract(FluidPortAccess port) {
        try {
            return port.canExtract();
        } catch (RuntimeException ex) {
            return false;
        }
    }

    static ItemStackData safeSlotGet(SlotAccess slot) {
        if (slot == null) return null;
        try {
            ItemStackData stack = slot.get();
            return stack == null || stack.count <= 0 ? null : stack;
        } catch (RuntimeException ex) {
            return null;
        }
    }

    static FluidStackData normalizeFluid(FluidStackData data) {
        if (data == null || data.amount <= 0) return null;
        if (data.fluid == null || data.fluid.isEmpty()) return null;
        return data;
    }

    static FluidStackData safePortGet(FluidPortAccess port) {
        if (port == null) return null;
        try {
            return normalizeFluid(port.get());
        } catch (RuntimeException ex) {
            return null;
        }
    }

    static FluidStackData simulateDrain(FluidPortAccess port, int amount) {
        if (port == null || amount <= 0) return null;
        try {
            return normalizeFluid(port.drain(amount, true));
        } catch (RuntimeException ex) {
            return null;
        }
    }

    static int simulateFill(FluidPortAccess port, FluidStackData fluid) {
        if (port == null || fluid == null || fluid.amount <= 0) return 0;
        try {
            int accepted = port.fill(fluid, true);
            return Math.max(0, Math.min(accepted, fluid.amount));
        } catch (RuntimeException ex) {
            return 0;
        }
    }

    static void fillBackQuietly(FluidPortAccess port, FluidStackData fluid) {
        if (port == null || fluid == null || fluid.amount <= 0) return;
        try {
            port.fill(fluid, false);
        } catch (RuntimeException e) {
            TeaMod.LOG.debug("storage move: failed to refill fluid port", e);
        }
    }

    static boolean hasSelectableSlots(ContainerAccess container, String role) {
        try {
            String effective = role == null || role.isEmpty() ? Roles.ALL : role;
            List<SlotAccess> slots = container.slotsByRole(effective);
            return slots != null && !slots.isEmpty();
        } catch (RuntimeException ex) {
            return false;
        }
    }

    static boolean hasSelectableFluidPorts(ContainerAccess container, String role) {
        try {
            String effective = role == null || role.isEmpty() ? Roles.ALL : role;
            List<FluidPortAccess> ports = container.fluidPortsByRole(effective);
            return ports != null && !ports.isEmpty();
        } catch (RuntimeException ex) {
            return false;
        }
    }

    static SlotPlan planSlotInsert(List<SlotAccess> targets, ItemStackData prototype, long budget) {
        List<SlotChange> changes = new ArrayList<SlotChange>();
        long remaining = Math.max(0L, budget);
        long total = 0L;
        for (SlotAccess slot : targets) {
            if (remaining <= 0) break;
            if (slot == null) continue;
            boolean canInsert;
            int capacity;
            try {
                canInsert = slot.canInsert();
                capacity = slot.capacity();
            } catch (RuntimeException ex) {
                continue;
            }
            if (!canInsert || capacity <= 0) continue;
            ItemStackData current = safeSlotGet(slot);
            long space;
            if (current == null || current.count <= 0) {
                space = capacity;
            } else if (current.sameItem(prototype)) {
                space = (long) capacity - (long) current.count;
            } else {
                continue;
            }
            if (space <= 0) continue;
            long put = Math.min(space, remaining);
            if (put > Integer.MAX_VALUE) put = Integer.MAX_VALUE;
            if (put <= 0) continue;
            int putInt = (int) put;
            int newCount = (current == null || current.count <= 0) ? putInt : current.count + putInt;
            ItemStackData target = current == null || current.count <= 0 ? prototype.withCount(newCount)
                : current.withCount(newCount);
            changes.add(new SlotChange(slot, current, target));
            total += putInt;
            remaining -= putInt;
        }
        return new SlotPlan(changes, total);
    }

    static FluidPlan planFluidInsert(List<FluidPortAccess> targets, FluidStackData prototype, long budget) {
        List<FluidAlloc> allocations = new ArrayList<FluidAlloc>();
        long remaining = Math.max(0L, budget);
        long total = 0L;
        for (FluidPortAccess port : targets) {
            if (remaining <= 0) break;
            if (port == null || !canInsert(port)) continue;
            int capacity;
            try {
                capacity = port.capacity();
            } catch (RuntimeException ex) {
                capacity = 0;
            }
            if (capacity <= 0) continue;
            FluidStackData current = safePortGet(port);
            if (current != null && current.amount > 0 && !current.sameFluid(prototype)) continue;
            long used = current == null ? 0L : Math.max(0L, current.amount);
            long space = (long) capacity - used;
            if (space <= 0) continue;
            long proposeLong = Math.min(space, remaining);
            if (proposeLong <= 0) continue;
            int propose = (int) Math.min(proposeLong, (long) Integer.MAX_VALUE);
            if (propose <= 0) continue;
            int accepted = simulateFill(port, prototype.withAmount(propose));
            accepted = clamp(accepted, 0, propose);
            if (accepted <= 0) continue;
            allocations.add(new FluidAlloc(port, accepted));
            total += accepted;
            remaining -= accepted;
        }
        return new FluidPlan(allocations, total);
    }

    static List<FluidAlloc> truncateFluidPlan(List<FluidAlloc> plan, long amount) {
        List<FluidAlloc> out = new ArrayList<FluidAlloc>();
        long remaining = Math.max(0L, amount);
        for (FluidAlloc alloc : plan) {
            if (remaining <= 0) break;
            int take = (int) Math.min((long) alloc.amount, remaining);
            if (take <= 0) continue;
            out.add(new FluidAlloc(alloc.port, take));
            remaining -= take;
        }
        return out;
    }

    static long inWorldDelta(List<SlotChange> changes, ItemStackData prototype, long cap) {
        long delta = 0L;
        for (SlotChange change : changes) {
            ItemStackData live;
            try {
                live = change.slot.get();
            } catch (RuntimeException ex) {
                live = change.target;
            }
            delta += matchingCount(live, prototype) - matchingCount(change.initial, prototype);
        }
        return clamp(delta, 0L, cap);
    }

    static Map<String, Long> missingItemsByKey(List<SlotRemoval> removals) {
        Map<String, Long> missing = new LinkedHashMap<String, Long>();
        for (SlotRemoval removal : removals) {
            if (removal.initial == null) continue;
            int before = Math.max(0, removal.initial.count);
            int after = removal.after == null ? 0 : Math.max(0, removal.after.count);
            long removed = (long) before - (long) after;
            if (removed <= 0) continue;
            ItemStackData live;
            try {
                live = removal.slot.get();
            } catch (RuntimeException ex) {
                live = removal.after;
            }
            int liveCount = 0;
            if (live != null && live.sameItem(removal.initial)) liveCount = Math.max(0, live.count);
            long stillMissing = Math.min(removed, Math.max(0L, (long) before - (long) liveCount));
            if (stillMissing <= 0) continue;
            String key = AeResourceViews.key(removal.initial);
            Long existing = missing.get(key);
            missing.put(key, Long.valueOf((existing == null ? 0L : existing.longValue()) + stillMissing));
        }
        return missing;
    }

    static long matchingCount(ItemStackData stack, ItemStackData prototype) {
        if (stack == null || prototype == null || stack.count <= 0) return 0L;
        return stack.sameItem(prototype) ? stack.count : 0L;
    }

    static long clamp(long value, long min, long max) {
        if (value < min) return min;
        if (value > max) return max;
        return value;
    }

    static int clamp(int value, int min, int max) {
        if (value < min) return min;
        if (value > max) return max;
        return value;
    }

    static String message(Throwable t) {
        if (t == null) return "unknown error";
        String message = t.getMessage();
        return message == null || message.isEmpty() ? t.toString() : message;
    }

    static String appendNote(String existing, String note) {
        if (existing == null || existing.isEmpty()) return note;
        if (note == null || note.isEmpty()) return existing;
        return existing + "; " + note;
    }

    static String joinNotes(List<String> notes) {
        String out = "";
        for (String note : notes) out = appendNote(out, note);
        return out;
    }

    static RuntimeException applyFailure(RuntimeException failure, String note) {
        String base = message(failure);
        String message = note == null || note.isEmpty() ? base : base + " (" + note + ")";
        if (failure instanceof TeaException) {
            TeaException tea = (TeaException) failure;
            return new TeaException(tea.code, message, tea);
        }
        return new TeaException(ErrorCodes.INTERNAL, "storage move failed: " + message, failure);
    }

    static TeaException transactionFailure(WriteTransactionException failure, String restoreNote) {
        TeaException converted = failure.toTeaException(ErrorCodes.INTERNAL, "storage move failed");
        if (restoreNote == null || restoreNote.isEmpty()) return converted;
        return new TeaException(converted.code, converted.getMessage() + " (" + restoreNote + ")", converted);
    }

    static final class SlotPlan {

        final List<SlotChange> changes;
        final long total;

        SlotPlan(List<SlotChange> changes, long total) {
            this.changes = changes;
            this.total = total;
        }
    }

    static final class SlotChange {

        final SlotAccess slot;
        final ItemStackData initial;
        final ItemStackData target;

        SlotChange(SlotAccess slot, ItemStackData initial, ItemStackData target) {
            this.slot = slot;
            this.initial = initial;
            this.target = target;
        }
    }

    static final class SlotRemoval {

        final SlotAccess slot;
        final ItemStackData initial;
        final ItemStackData after;

        SlotRemoval(SlotAccess slot, ItemStackData initial, ItemStackData after) {
            this.slot = slot;
            this.initial = initial;
            this.after = after;
        }
    }

    static final class FluidPlan {

        final List<FluidAlloc> allocations;
        final long total;

        FluidPlan(List<FluidAlloc> allocations, long total) {
            this.allocations = allocations;
            this.total = total;
        }
    }

    static final class FluidAlloc {

        final FluidPortAccess port;
        final int amount;

        FluidAlloc(FluidPortAccess port, int amount) {
            this.port = port;
            this.amount = amount;
        }
    }

    static final class ItemInjectPlan {

        final SlotAccess slot;
        final ItemStackData initial;
        final int take;
        final AeStoredResource candidate;

        ItemInjectPlan(SlotAccess slot, ItemStackData initial, int take, AeStoredResource candidate) {
            this.slot = slot;
            this.initial = initial;
            this.take = take;
            this.candidate = candidate;
        }
    }

    static final class ItemInjected {

        final ItemInjectPlan plan;
        final int accepted;

        ItemInjected(ItemInjectPlan plan, int accepted) {
            this.plan = plan;
            this.accepted = accepted;
        }
    }

    static final class FluidInjectPlan {

        final FluidPortAccess port;
        final FluidStackData fluid;
        final int take;
        final AeStoredResource candidate;

        FluidInjectPlan(FluidPortAccess port, FluidStackData fluid, int take, AeStoredResource candidate) {
            this.port = port;
            this.fluid = fluid;
            this.take = take;
            this.candidate = candidate;
        }
    }

    static final class FluidInjected {

        final FluidInjectPlan plan;
        final int accepted;

        FluidInjected(FluidInjectPlan plan, int accepted) {
            this.plan = plan;
            this.accepted = accepted;
        }
    }

    static final class FluidDrained {

        final FluidPortAccess port;
        final FluidStackData fluid;
        final int amount;
        final int originalAmount;

        FluidDrained(FluidPortAccess port, FluidStackData fluid, int amount, int originalAmount) {
            this.port = port;
            this.fluid = fluid;
            this.amount = amount;
            this.originalAmount = originalAmount;
        }
    }
}
