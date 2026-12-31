package com.koracan.tea.ae.storage;

import java.util.List;

import com.koracan.tea.ae.AeStoredResource;
import com.koracan.tea.ae.storage.AeStorageMoveSupport.FluidAlloc;
import com.koracan.tea.ae.storage.AeStorageMoveSupport.FluidPlan;
import com.koracan.tea.ae.storage.AeStorageMoveSupport.SlotChange;
import com.koracan.tea.ae.storage.AeStorageMoveSupport.SlotPlan;
import com.koracan.tea.model.ErrorCodes;
import com.koracan.tea.model.FluidPortAccess;
import com.koracan.tea.model.FluidStackData;
import com.koracan.tea.model.ItemStackData;
import com.koracan.tea.model.SlotAccess;
import com.koracan.tea.model.TeaException;
import com.koracan.tea.world.WriteTransaction;
import com.koracan.tea.world.WriteTransactionException;

final class AeStorageExtraction {

    private final AeStorageAccess access;

    AeStorageExtraction(AeStorageAccess access) {
        this.access = access;
    }

    StorageMoveResult extractItems(String handle, AeStoredResource available, long availableCount,
        List<SlotAccess> targets, boolean dryRun) {
        SlotPlan plan = AeStorageMoveSupport.planSlotInsert(targets, available.item, availableCount);
        long planned = plan.total;
        if (dryRun) return AeStorageMoveSupport.result(planned, true);
        if (planned <= 0) return AeStorageMoveSupport.result(0L, false);

        AeStoredResource extracted = access.extract(handle, available, planned);
        long actual = extracted == null ? 0L : AeStorageMoveSupport.clamp(extracted.count, 0L, planned);
        if (actual <= 0) return AeStorageMoveSupport.result(0L, false);
        ItemStackData prototype = extracted.item != null ? extracted.item : available.item;
        SlotPlan appliedPlan = actual == planned ? plan
            : AeStorageMoveSupport.planSlotInsert(targets, prototype, actual);

        WriteTransaction transaction = new WriteTransaction();
        try {
            for (SlotChange change : appliedPlan.changes) {
                AeStorageMoveSupport
                    .applySlotWrite(transaction, "extract item slot", change.slot, change.target, change.initial);
            }
            transaction.commit();
            return AeStorageMoveSupport.result(actual, false);
        } catch (WriteTransactionException failure) {
            long inWorld = AeStorageMoveSupport.inWorldDelta(appliedPlan.changes, prototype, actual);
            long toRestore = AeStorageMoveSupport.clamp(actual - inWorld, 0L, actual);
            String note = restoreToAe(handle, extracted, toRestore, "items");
            throw AeStorageMoveSupport.transactionFailure(failure, note);
        }
    }

    StorageMoveResult extractFluids(String handle, AeStoredResource available, long availableCount,
        List<FluidPortAccess> targets, boolean dryRun) {
        FluidPlan plan = AeStorageMoveSupport.planFluidInsert(targets, available.fluid, availableCount);
        long planned = plan.total;
        if (dryRun) return AeStorageMoveSupport.result(planned, true);
        if (planned <= 0) return AeStorageMoveSupport.result(0L, false);

        AeStoredResource extracted = access.extract(handle, available, planned);
        long actual = extracted == null ? 0L : AeStorageMoveSupport.clamp(extracted.count, 0L, planned);
        if (actual <= 0) return AeStorageMoveSupport.result(0L, false);
        FluidStackData prototype = extracted.fluid != null ? extracted.fluid : available.fluid;
        List<FluidAlloc> allocations = actual == planned ? plan.allocations
            : AeStorageMoveSupport.truncateFluidPlan(plan.allocations, actual);

        WriteTransaction transaction = new WriteTransaction();
        final long[] inWorld = { 0L };
        long remaining = actual;
        try {
            for (final FluidAlloc alloc : allocations) {
                if (remaining <= 0) break;
                final int want = (int) Math.min((long) alloc.amount, remaining);
                if (want <= 0) continue;
                final int[] accepted = { 0 };
                transaction.apply("extract fluid port fill", () -> {
                    accepted[0] = AeStorageMoveSupport
                        .clamp(alloc.port.fill(prototype.withAmount(want), false), 0, want);
                    inWorld[0] += accepted[0];
                }, () -> {
                    int got = accepted[0];
                    if (got <= 0) return;
                    FluidStackData back = AeStorageMoveSupport.normalizeFluid(alloc.port.drain(got, false));
                    if (back == null || back.amount <= 0 || !back.sameFluid(prototype)) {
                        throw new IllegalStateException("could not drain back " + got + " mB of " + prototype.fluid);
                    }
                    int drained = Math.min(back.amount, got);
                    if (back.amount > drained) {
                        AeStorageMoveSupport.fillBackQuietly(alloc.port, back.withAmount(back.amount - drained));
                    }
                    inWorld[0] -= drained;
                });
                remaining -= accepted[0];
            }
            transaction.commit();
            long moved = actual - remaining;
            if (remaining > 0) {
                long restored;
                try {
                    restored = AeStorageMoveSupport.clamp(access.inject(handle, extracted, remaining), 0L, remaining);
                } catch (RuntimeException ex) {
                    throw AeStorageMoveSupport.applyFailure(
                        ex,
                        "could not restore " + remaining + " mB of " + prototype.fluid + " to AE storage");
                }
                if (restored < remaining) {
                    throw new TeaException(
                        ErrorCodes.INTERNAL,
                        "could not restore " + (remaining - restored) + " mB of " + prototype.fluid + " to AE storage");
                }
            }
            return AeStorageMoveSupport.result(moved, false);
        } catch (WriteTransactionException failure) {
            long toRestore = AeStorageMoveSupport.clamp(actual - inWorld[0], 0L, actual);
            String note = restoreToAe(handle, extracted, toRestore, "mB of " + prototype.fluid);
            throw AeStorageMoveSupport.transactionFailure(failure, note);
        }
    }

    private String restoreToAe(String handle, AeStoredResource extracted, long toRestore, String unit) {
        if (toRestore <= 0 || extracted == null) return "";
        try {
            long restored = AeStorageMoveSupport.clamp(access.inject(handle, extracted, toRestore), 0L, toRestore);
            if (restored < toRestore) {
                return "could not restore " + (toRestore - restored) + " " + unit + " to AE storage";
            }
            return "";
        } catch (RuntimeException ex) {
            return "could not restore " + toRestore
                + " "
                + unit
                + " to AE storage: "
                + AeStorageMoveSupport.message(ex);
        }
    }
}
