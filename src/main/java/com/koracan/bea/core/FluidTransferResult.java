package com.koracan.bea.core;

import com.google.gson.JsonObject;
import com.koracan.bea.model.FluidStackData;

/** Outcome of a fluid transfer simulation or apply. */
public final class FluidTransferResult {

    /** Amount moved (or that would be moved when dryRun) in mB. */
    public final int moved;
    public final boolean dryRun;
    /** Fluid type and moved amount; never null (empty name with amount 0 when nothing moved). */
    public final FluidStackData fluid;
    /** Remaining insertable capacity in the target fluid port selection after the transfer. */
    public final int toCapacityLeft;

    public FluidTransferResult(int moved, boolean dryRun, FluidStackData fluid, int toCapacityLeft) {
        this.moved = moved;
        this.dryRun = dryRun;
        FluidStackData base = fluid == null ? new FluidStackData("", moved, "") : fluid;
        this.fluid = base.amount == moved ? base : base.withAmount(moved);
        this.toCapacityLeft = toCapacityLeft;
    }

    public JsonObject toJson() {
        JsonObject o = new JsonObject();
        o.addProperty("moved", moved);
        o.addProperty("dryRun", dryRun);
        o.add("fluid", fluid.toJson());
        o.addProperty("toCapacityLeft", toCapacityLeft);
        return o;
    }
}
