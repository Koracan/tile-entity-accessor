package com.koracan.tea.model;

import com.google.gson.JsonObject;

public final class FluidStackData {

    public final String fluid;

    public final int amount;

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

    public boolean sameFluid(FluidStackData other) {
        if (other == null) return false;
        return fluid.equals(other.fluid);
    }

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
