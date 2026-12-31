package com.koracan.tea.core;

import com.koracan.tea.model.FluidStackData;

public final class FluidTransferResult {

    public final int moved;
    public final boolean dryRun;
    public final FluidStackData fluid;
    public final int toCapacityLeft;

    public FluidTransferResult(int moved, boolean dryRun, FluidStackData fluid, int toCapacityLeft) {
        this.moved = moved;
        this.dryRun = dryRun;
        FluidStackData base = fluid == null ? new FluidStackData("", moved, "") : fluid;
        this.fluid = base.amount == moved ? base : base.withAmount(moved);
        this.toCapacityLeft = toCapacityLeft;
    }
}
