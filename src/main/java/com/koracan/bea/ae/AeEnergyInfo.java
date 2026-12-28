package com.koracan.bea.ae;

import com.google.gson.JsonObject;

/** Read-only snapshot of an AE network's energy grid. */
public final class AeEnergyInfo {

    public final double stored;
    public final double maxStored;
    public final double avgUsage;
    public final double avgInjection;

    public AeEnergyInfo(double stored, double maxStored, double avgUsage, double avgInjection) {
        this.stored = stored;
        this.maxStored = maxStored;
        this.avgUsage = avgUsage;
        this.avgInjection = avgInjection;
    }

    public static AeEnergyInfo empty() {
        return new AeEnergyInfo(0, 0, 0, 0);
    }

    public JsonObject toJson() {
        JsonObject o = new JsonObject();
        o.addProperty("stored", stored);
        o.addProperty("maxStored", maxStored);
        o.addProperty("avgUsage", avgUsage);
        o.addProperty("avgInjection", avgInjection);
        return o;
    }
}
