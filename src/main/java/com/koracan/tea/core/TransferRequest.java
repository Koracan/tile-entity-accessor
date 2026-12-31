package com.koracan.tea.core;

import com.koracan.tea.model.ItemQueryText;

public final class TransferRequest {

    public final boolean fluidMode;
    public final SlotSelector fromSlot;
    public final SlotSelector toSlot;
    public final FluidSelector fromFluid;
    public final FluidSelector toFluid;
    public final ItemQueryText item;
    public final String fluid;
    public final int count;
    public final boolean dryRun;

    private TransferRequest(boolean fluidMode, SlotSelector fromSlot, SlotSelector toSlot, FluidSelector fromFluid,
        FluidSelector toFluid, ItemQueryText item, String fluid, int count, boolean dryRun) {
        this.fluidMode = fluidMode;
        this.fromSlot = fromSlot;
        this.toSlot = toSlot;
        this.fromFluid = fromFluid;
        this.toFluid = toFluid;
        this.item = item;
        this.fluid = fluid;
        this.count = count;
        this.dryRun = dryRun;
    }

    public static TransferRequest items(SlotSelector from, SlotSelector to, ItemQueryText item, int count,
        boolean dryRun) {
        return new TransferRequest(false, from, to, null, null, item, null, count, dryRun);
    }

    public static TransferRequest items(SlotSelector from, SlotSelector to, String item, int count, boolean dryRun) {
        return items(from, to, item == null ? null : ItemQueryText.of(item), count, dryRun);
    }

    public static TransferRequest fluid(FluidSelector from, FluidSelector to, String fluid, int count, boolean dryRun) {
        return new TransferRequest(true, null, null, from, to, null, fluid, count, dryRun);
    }
}
