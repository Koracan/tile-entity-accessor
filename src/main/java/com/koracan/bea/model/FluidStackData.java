package com.koracan.bea.model;

import com.google.gson.JsonObject;

/** Pure-data description of a fluid stack, independent of Minecraft classes. Amounts are in mB. */
public final class FluidStackData {

    /** Forge fluid name, e.g. "water". */
    public final String fluid;
    /** Amount in mB. */
    public final int amount;
    /** Human readable display name (English), may be empty. */
    public final String display;

    public FluidStackData(String fluid, int amount, String display) {
        this.fluid = fluid == null ? "" : fluid;
        this.amount = amount;
        this.display = display == null ? "" : display;
    }

    public FluidStackData(String fluid, int amount) {
        this(fluid, amount, "");
    }

    public FluidStackData withAmount(int newAmount) {
        return new FluidStackData(fluid, newAmount, display);
    }

    /** Same fluid type, ignoring amount. */
    public boolean sameFluid(FluidStackData other) {
        if (other == null) return false;
        return fluid.equals(other.fluid);
    }

    /** Compact JSON representation: {fluid, amount, display?}. */
    public JsonObject toJson() {
        JsonObject o = new JsonObject();
        o.addProperty("fluid", fluid);
        o.addProperty("amount", amount);
        if (!display.isEmpty()) o.addProperty("display", display);
        return o;
    }

    @Override
    public String toString() {
        return amount + " mB " + fluid + (display.isEmpty() ? "" : " (" + display + ")");
    }
}
