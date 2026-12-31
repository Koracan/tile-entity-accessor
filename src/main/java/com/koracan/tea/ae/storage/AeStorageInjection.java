package com.koracan.tea.ae.storage;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import com.koracan.tea.TeaMod;
import com.koracan.tea.ae.AeResourceViews;
import com.koracan.tea.ae.AeStoredResource;
import com.koracan.tea.ae.ResourceRef;
import com.koracan.tea.ae.storage.AeStorageMoveSupport.FluidDrained;
import com.koracan.tea.ae.storage.AeStorageMoveSupport.FluidInjectPlan;
import com.koracan.tea.ae.storage.AeStorageMoveSupport.FluidInjected;
import com.koracan.tea.ae.storage.AeStorageMoveSupport.ItemInjectPlan;
import com.koracan.tea.ae.storage.AeStorageMoveSupport.ItemInjected;
import com.koracan.tea.ae.storage.AeStorageMoveSupport.SlotRemoval;
import com.koracan.tea.model.FluidPortAccess;
import com.koracan.tea.model.FluidStackData;
import com.koracan.tea.model.ItemStackData;
import com.koracan.tea.model.SlotAccess;
import com.koracan.tea.world.WriteTransaction;
import com.koracan.tea.world.WriteTransactionException;

final class AeStorageInjection {

    private final AeStorageAccess access;

    AeStorageInjection(AeStorageAccess access) {
        this.access = access;
    }

    StorageMoveResult injectItems(String handle, ResourceRef key, List<SlotAccess> slots, long count, boolean dryRun) {
        List<ItemInjectPlan> plans = new ArrayList<ItemInjectPlan>();
        long budget = count;
        for (SlotAccess slot : slots) {
            if (budget <= 0) break;
            if (!AeStorageMoveSupport.canExtract(slot)) continue;
            ItemStackData current = AeStorageMoveSupport.safeSlotGet(slot);
            if (current == null || current.count <= 0) continue;
            if (key != null && !key.matches(current)) continue;
            int want = (int) Math.min((long) current.count, budget);
            if (want <= 0) continue;
            AeStoredResource candidate = AeStoredResource.item(current.withCount(want), want, false);
            long accepted = AeStorageMoveSupport.clamp(access.simulateInject(handle, candidate, want), 0L, want);
            if (accepted <= 0) continue;
            plans.add(new ItemInjectPlan(slot, current, (int) accepted, candidate));
            budget -= accepted;
        }
        long planned = 0L;
        for (ItemInjectPlan plan : plans) planned += plan.take;
        if (dryRun) return AeStorageMoveSupport.result(planned, true);
        if (planned <= 0) return AeStorageMoveSupport.result(0L, false);

        List<ItemInjected> injected = new ArrayList<ItemInjected>();
        long injectedTotal = 0L;
        WriteTransaction aeTransaction = new WriteTransaction();
        try {
            for (final ItemInjectPlan plan : plans) {
                final int[] accepted = { 0 };
                aeTransaction.apply("inject items into AE storage", () -> {
                    accepted[0] = (int) AeStorageMoveSupport
                        .clamp(access.inject(handle, plan.candidate, plan.take), 0L, plan.take);
                    if (accepted[0] > 0) injected.add(new ItemInjected(plan, accepted[0]));
                }, () -> {
                    if (accepted[0] <= 0) return;
                    AeStoredResource out = access.extract(handle, plan.candidate, accepted[0]);
                    long got = out == null ? 0L : AeStorageMoveSupport.clamp(out.count, 0L, accepted[0]);
                    if (got < accepted[0]) {
                        throw new IllegalStateException(
                            "could not restore " + (accepted[0] - got) + " items from AE storage");
                    }
                });
                injectedTotal += accepted[0];
            }
            aeTransaction.commit();
        } catch (WriteTransactionException failure) {
            throw failure.toApplicationError("storage move failed");
        }
        if (injectedTotal <= 0) return AeStorageMoveSupport.result(0L, false);

        List<SlotRemoval> attempted = new ArrayList<SlotRemoval>();
        WriteTransaction worldTransaction = new WriteTransaction();
        try {
            for (final ItemInjected app : injected) {
                final SlotAccess slot = app.plan.slot;
                final ItemStackData[] liveHolder = { null };
                worldTransaction.apply("remove injected items from source slot", () -> {
                    ItemStackData live = slot.get();
                    if (live == null || live.count < app.accepted || !live.sameItem(app.plan.initial)) {
                        throw new IllegalStateException("source slot changed while injecting");
                    }
                    liveHolder[0] = live;
                    ItemStackData after = live.count == app.accepted ? null : live.withCount(live.count - app.accepted);
                    SlotRemoval removal = new SlotRemoval(slot, live, after);
                    attempted.add(removal);
                    try {
                        slot.set(after);
                    } catch (RuntimeException failure) {
                        try {
                            slot.set(live);
                        } catch (RuntimeException e) {
                            TeaMod.LOG.warn("storage move: failed to restore source slot after failed update", e);
                        }
                        throw failure;
                    }
                }, () -> { if (liveHolder[0] != null) slot.set(liveHolder[0]); });
            }
            worldTransaction.commit();
            return AeStorageMoveSupport.result(injectedTotal, false);
        } catch (WriteTransactionException failure) {
            String note = extractBackItems(handle, injected, AeStorageMoveSupport.missingItemsByKey(attempted));
            throw AeStorageMoveSupport.transactionFailure(failure, note);
        }
    }

    StorageMoveResult injectFluids(String handle, ResourceRef key, List<FluidPortAccess> ports, long count,
        boolean dryRun) {
        List<FluidInjectPlan> plans = new ArrayList<FluidInjectPlan>();
        long budget = count;
        for (FluidPortAccess port : ports) {
            if (budget <= 0) break;
            if (!AeStorageMoveSupport.canExtract(port)) continue;
            FluidStackData current = AeStorageMoveSupport.safePortGet(port);
            if (current == null || current.amount <= 0) continue;
            if (key != null && !key.matches(current)) continue;
            int want = (int) Math.min((long) current.amount, budget);
            if (want <= 0) continue;
            FluidStackData simulatedDrain = AeStorageMoveSupport.simulateDrain(port, want);
            if (simulatedDrain == null || simulatedDrain.amount <= 0 || !simulatedDrain.sameFluid(current)) {
                continue;
            }
            int available = Math.min(simulatedDrain.amount, want);
            if (available <= 0) continue;
            AeStoredResource candidate = AeStoredResource.fluid(current.withAmount(available), available, false);
            long accepted = AeStorageMoveSupport
                .clamp(access.simulateInject(handle, candidate, available), 0L, available);
            if (accepted <= 0) continue;
            plans.add(new FluidInjectPlan(port, current, (int) accepted, candidate));
            budget -= accepted;
        }
        long planned = 0L;
        for (FluidInjectPlan plan : plans) planned += plan.take;
        if (dryRun) return AeStorageMoveSupport.result(planned, true);
        if (planned <= 0) return AeStorageMoveSupport.result(0L, false);

        List<FluidInjected> injected = new ArrayList<FluidInjected>();
        long injectedTotal = 0L;
        WriteTransaction aeTransaction = new WriteTransaction();
        try {
            for (final FluidInjectPlan plan : plans) {
                final int[] accepted = { 0 };
                aeTransaction.apply("inject fluid into AE storage", () -> {
                    accepted[0] = (int) AeStorageMoveSupport
                        .clamp(access.inject(handle, plan.candidate, plan.take), 0L, plan.take);
                    if (accepted[0] > 0) injected.add(new FluidInjected(plan, accepted[0]));
                }, () -> {
                    if (accepted[0] <= 0) return;
                    AeStoredResource out = access.extract(handle, plan.candidate, accepted[0]);
                    long got = out == null ? 0L : AeStorageMoveSupport.clamp(out.count, 0L, accepted[0]);
                    if (got < accepted[0]) {
                        throw new IllegalStateException(
                            "could not restore " + (accepted[0] - got) + " mB from AE storage");
                    }
                });
                injectedTotal += accepted[0];
            }
            aeTransaction.commit();
        } catch (WriteTransactionException failure) {
            throw failure.toApplicationError("storage move failed");
        }
        if (injectedTotal <= 0) return AeStorageMoveSupport.result(0L, false);

        List<FluidDrained> attempted = new ArrayList<FluidDrained>();
        WriteTransaction worldTransaction = new WriteTransaction();
        try {
            for (final FluidInjected app : injected) {
                final FluidPortAccess port = app.plan.port;
                final int want = app.accepted;
                final FluidDrained[] drainedHolder = { null };
                worldTransaction.apply("drain injected fluid from source port", () -> {
                    FluidStackData out = AeStorageMoveSupport.normalizeFluid(port.drain(want, false));
                    if (out == null || out.amount <= 0 || !out.sameFluid(app.plan.fluid)) {
                        if (out != null && out.amount > 0 && !out.sameFluid(app.plan.fluid)) {
                            AeStorageMoveSupport.fillBackQuietly(port, out);
                        }
                        throw new IllegalStateException(
                            "fluid port did not drain " + want + " mB of " + app.plan.fluid.fluid);
                    }
                    int got = Math.min(out.amount, want);
                    if (out.amount > got) {
                        AeStorageMoveSupport.fillBackQuietly(port, out.withAmount(out.amount - got));
                    }
                    FluidDrained drained = new FluidDrained(port, app.plan.fluid, got, app.plan.fluid.amount);
                    drainedHolder[0] = drained;
                    attempted.add(drained);
                }, () -> {
                    FluidDrained drained = drainedHolder[0];
                    if (drained == null) return;
                    int accepted = AeStorageMoveSupport
                        .clamp(port.fill(drained.fluid.withAmount(drained.amount), false), 0, drained.amount);
                    int missing = Math.max(0, drained.amount - accepted);
                    if (missing > 0) {
                        throw new IllegalStateException(
                            "could not restore " + missing + " mB of " + drained.fluid.fluid);
                    }
                });
                FluidDrained drained = drainedHolder[0];
                int got = drained == null ? 0 : drained.amount;
                if (got < want) {
                    try {
                        worldTransaction.rollback();
                    } catch (WriteTransactionException rollbackFailure) {
                        String note = extractBackFluids(handle, injected, missingFluidsByKey(attempted));
                        throw AeStorageMoveSupport.transactionFailure(rollbackFailure, note);
                    }
                    String note = extractBackFluids(handle, injected, missingFluidsByKey(attempted));
                    throw AeStorageMoveSupport.applyFailure(
                        new IllegalStateException(
                            "fluid port drained only " + got + " of " + want + " mB of " + app.plan.fluid.fluid),
                        note);
                }
            }
            worldTransaction.commit();
            return AeStorageMoveSupport.result(injectedTotal, false);
        } catch (WriteTransactionException failure) {
            String note = extractBackFluids(handle, injected, missingFluidsByKey(attempted));
            throw AeStorageMoveSupport.transactionFailure(failure, note);
        }
    }

    private String extractBackItems(String handle, List<ItemInjected> injected, Map<String, Long> keepByKey) {
        Map<String, Long> keep = new LinkedHashMap<String, Long>();
        if (keepByKey != null) keep.putAll(keepByKey);
        long shortage = 0L;
        List<String> notes = new ArrayList<String>();
        for (int i = injected.size() - 1; i >= 0; i--) {
            ItemInjected app = injected.get(i);
            String key = AeResourceViews.key(app.plan.candidate.item);
            long keepFor = keep.containsKey(key) ? keep.get(key)
                .longValue() : 0L;
            long useKeep = Math.min((long) app.accepted, keepFor);
            if (useKeep > 0) keep.put(key, Long.valueOf(Math.max(0L, keepFor - useKeep)));
            long want = (long) app.accepted - useKeep;
            if (want <= 0) continue;
            try {
                AeStoredResource out = access.extract(handle, app.plan.candidate, want);
                long got = out == null ? 0L : AeStorageMoveSupport.clamp(out.count, 0L, want);
                shortage += want - got;
            } catch (RuntimeException ex) {
                notes.add("could not restore items from AE storage: " + AeStorageMoveSupport.message(ex));
                shortage += want;
            }
        }
        if (shortage > 0) notes.add("could not restore " + shortage + " items from AE storage");
        return AeStorageMoveSupport.joinNotes(notes);
    }

    private String extractBackFluids(String handle, List<FluidInjected> injected, Map<String, Long> keepByKey) {
        Map<String, Long> keep = new LinkedHashMap<String, Long>();
        if (keepByKey != null) keep.putAll(keepByKey);
        long shortage = 0L;
        List<String> notes = new ArrayList<String>();
        for (int i = injected.size() - 1; i >= 0; i--) {
            FluidInjected app = injected.get(i);
            String key = AeResourceViews.key(app.plan.candidate.fluid);
            long keepFor = keep.containsKey(key) ? keep.get(key)
                .longValue() : 0L;
            long useKeep = Math.min((long) app.accepted, keepFor);
            if (useKeep > 0) keep.put(key, Long.valueOf(Math.max(0L, keepFor - useKeep)));
            long want = (long) app.accepted - useKeep;
            if (want <= 0) continue;
            try {
                AeStoredResource out = access.extract(handle, app.plan.candidate, want);
                long got = out == null ? 0L : AeStorageMoveSupport.clamp(out.count, 0L, want);
                shortage += want - got;
            } catch (RuntimeException ex) {
                notes.add("could not restore fluid to AE storage: " + AeStorageMoveSupport.message(ex));
                shortage += want;
            }
        }
        if (shortage > 0) notes.add("could not restore " + shortage + " mB from AE storage");
        return AeStorageMoveSupport.joinNotes(notes);
    }

    private static Map<String, Long> missingFluidsByKey(List<FluidDrained> drained) {
        Map<String, Long> missing = new LinkedHashMap<String, Long>();
        for (FluidDrained entry : drained) {
            FluidStackData live = AeStorageMoveSupport.safePortGet(entry.port);
            long liveAmount = live != null && live.sameFluid(entry.fluid) ? live.amount : 0L;
            long missingAmount = Math.min((long) entry.amount, Math.max(0L, (long) entry.originalAmount - liveAmount));
            if (missingAmount <= 0) continue;
            String key = AeResourceViews.key(entry.fluid);
            Long existing = missing.get(key);
            missing.put(key, Long.valueOf((existing == null ? 0L : existing.longValue()) + missingAmount));
        }
        return missing;
    }
}
