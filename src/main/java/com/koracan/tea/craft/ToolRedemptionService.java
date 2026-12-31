package com.koracan.tea.craft;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;

import com.google.gson.JsonObject;
import com.koracan.tea.core.JsonParams;
import com.koracan.tea.core.SlotSelector;
import com.koracan.tea.core.TransferService;
import com.koracan.tea.model.ContainerAccess;
import com.koracan.tea.model.ErrorCodes;
import com.koracan.tea.model.ItemLookup;
import com.koracan.tea.model.ItemStackData;
import com.koracan.tea.model.SlotAccess;
import com.koracan.tea.model.TeaException;
import com.koracan.tea.model.WorldGateway;

/** Explicit ordinary-tool-to-single-use-tool redemption over live world slots. All writes are all-or-nothing. */
public final class ToolRedemptionService {

    private final WorldGateway gateway;

    public ToolRedemptionService(WorldGateway gateway) {
        if (gateway == null) throw new IllegalArgumentException("gateway must not be null");
        this.gateway = gateway;
    }

    public Result redeem(SlotSelector from, SlotSelector to, boolean dryRun) throws TeaException {
        if (from == null) throw new IllegalArgumentException("from selector is required");
        ContainerAccess fromAccess = gateway.open(from.handle);
        List<SlotAccess> selected = TransferService.selectSlots(fromAccess, from);
        if (selected.size() != 1) {
            throw JsonParams.invalid("'from' selector must match exactly one slot, matched " + selected.size());
        }
        SlotAccess source = selected.get(0);
        if (!source.canExtract()) {
            throw new TeaException(
                ErrorCodes.BAD_STATE,
                "Source slot cannot be extracted: " + source.ownerHandle() + "/" + source.index());
        }
        ItemStackData tool = source.get();
        if (tool == null) {
            throw new TeaException(
                ErrorCodes.BAD_STATE,
                "Source slot is empty: " + source.ownerHandle() + "/" + source.index());
        }
        ToolRedemption.Redemption redemption = ToolRedemption.prepare(tool);

        ContainerAccess toAccess = fromAccess;
        List<SlotAccess> destinationSlots;
        if (to != null) {
            toAccess = to.handle.equals(fromAccess.handle()) ? fromAccess : gateway.open(to.handle);
            destinationSlots = TransferService.selectSlots(toAccess, to);
        } else {
            destinationSlots = new ArrayList<SlotAccess>();
            destinationSlots.add(source);
            List<SlotAccess> containerSlots = fromAccess.slots();
            if (containerSlots != null) {
                for (SlotAccess slot : containerSlots) {
                    if (slot == null || sameSlot(slot, source)) continue;
                    destinationSlots.add(slot);
                }
            }
        }

        LinkedHashMap<String, SlotState> states = new LinkedHashMap<String, SlotState>();
        for (SlotAccess slot : destinationSlots) {
            if (slot == null) continue;
            String key = slotKey(slot);
            if (states.containsKey(key)) continue;
            if (sameSlot(slot, source)) {
                states.put(key, new SlotState(slot, tool, null, source.emptyCapacity(), source.canInsert()));
            } else {
                ItemStackData initial = slot.get();
                states.put(key, new SlotState(slot, initial, initial, slot.capacity(), slot.canInsert()));
            }
        }
        String sourceKey = slotKey(source);
        if (!states.containsKey(sourceKey)) {
            states.put(sourceKey, new SlotState(source, tool, null, source.emptyCapacity(), false));
        }

        int remaining = redemption.uses;
        for (SlotState state : states.values()) {
            if (remaining <= 0) break;
            if (!state.canInsert) continue;
            int space;
            if (state.current == null) {
                space = state.capacity;
            } else if (state.current.sameItem(redemption.redeemed)) {
                space = state.capacity - state.current.count;
            } else {
                continue;
            }
            if (space <= 0) continue;
            int put = Math.min(remaining, space);
            state.current = state.current == null ? redemption.redeemed.withCount(put)
                : state.current.withCount(state.current.count + put);
            remaining -= put;
        }
        if (remaining > 0) {
            throw new TeaException(
                ErrorCodes.BAD_STATE,
                "Not enough destination capacity for " + redemption.uses
                    + "x "
                    + redemption.redeemed.item
                    + ": "
                    + remaining
                    + " item(s) do not fit; pass 'to' with more space");
        }
        int capacityLeft = capacityLeft(states.values());
        if (!dryRun) applyChanges(states.values());
        return new Result(dryRun, redemption, fromAccess.handle(), source, toAccess.handle(), capacityLeft);
    }

    private static List<SlotState> changedStates(Iterable<SlotState> states) {
        List<SlotState> changed = new ArrayList<SlotState>();
        for (SlotState state : states) {
            if (!sameStack(state.initial, state.current)) changed.add(state);
        }
        return changed;
    }

    private static void applyChanges(Iterable<SlotState> states) {
        List<SlotState> changed = changedStates(states);
        List<SlotState> applied = new ArrayList<SlotState>();
        for (SlotState state : changed) {
            try {
                state.slot.set(state.current);
                applied.add(state);
            } catch (RuntimeException failure) {
                RuntimeException rollbackFailure = null;
                try {
                    state.slot.set(state.initial);
                } catch (RuntimeException ex) {
                    rollbackFailure = ex;
                }
                for (int i = applied.size() - 1; i >= 0; i--) {
                    SlotState done = applied.get(i);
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

    private static int capacityLeft(Iterable<SlotState> states) {
        long total = 0L;
        for (SlotState state : states) {
            if (!state.canInsert) continue;
            int current = state.current == null ? 0 : state.current.count;
            long free = Math.max(0L, (long) state.capacity - current);
            total += free;
            if (total >= Integer.MAX_VALUE) return Integer.MAX_VALUE;
        }
        return (int) total;
    }

    private static boolean sameStack(ItemStackData a, ItemStackData b) {
        if (a == b) return true;
        if (a == null || b == null) return false;
        return a.count == b.count && a.sameItem(b);
    }

    private static boolean sameSlot(SlotAccess a, SlotAccess b) {
        if (a == b) return true;
        if (a == null || b == null) return false;
        return slotKey(a).equals(slotKey(b));
    }

    private static String slotKey(SlotAccess slot) {
        return (slot.ownerHandle() == null ? "" : slot.ownerHandle()) + '\u0000' + slot.index();
    }

    private static final class SlotState {

        final SlotAccess slot;
        final ItemStackData initial;
        final int capacity;
        final boolean canInsert;
        ItemStackData current;

        SlotState(SlotAccess slot, ItemStackData initial, ItemStackData current, int capacity, boolean canInsert) {
            this.slot = slot;
            this.initial = initial;
            this.current = current;
            this.capacity = capacity;
            this.canInsert = canInsert;
        }
    }

    public static final class Result {

        public final boolean dryRun;
        public final ToolRedemption.Redemption redemption;
        public final String sourceHandle;
        public final SlotAccess sourceSlot;
        public final String destinationHandle;
        public final int toCapacityLeft;

        Result(boolean dryRun, ToolRedemption.Redemption redemption, String sourceHandle, SlotAccess sourceSlot,
            String destinationHandle, int toCapacityLeft) {
            this.dryRun = dryRun;
            this.redemption = redemption;
            this.sourceHandle = sourceHandle;
            this.sourceSlot = sourceSlot;
            this.destinationHandle = destinationHandle;
            this.toCapacityLeft = toCapacityLeft;
        }

        public JsonObject toJson(ItemLookup lookup) {
            JsonObject out = new JsonObject();
            out.addProperty("dryRun", dryRun);
            out.add("tool", redemption.tool.toJson(false, lookup));
            out.addProperty("toolType", redemption.type.name());
            out.addProperty("maxDurability", redemption.maxDurability);
            out.addProperty("damage", redemption.damage);
            out.addProperty("remainingDurability", redemption.remainingDurability);
            out.addProperty("durabilityPerUse", redemption.durabilityPerUse);
            out.addProperty("uses", redemption.uses);
            out.addProperty("unusedDurability", redemption.unusedDurability);
            out.add("redeemed", redemption.redeemed.toJson(false, lookup));
            JsonObject source = new JsonObject();
            source.addProperty("handle", sourceHandle);
            source.addProperty("owner", sourceSlot.ownerHandle());
            source.addProperty("slot", sourceSlot.index());
            out.add("source", source);
            out.addProperty("destination", destinationHandle);
            out.addProperty("toCapacityLeft", toCapacityLeft);
            return out;
        }
    }
}
