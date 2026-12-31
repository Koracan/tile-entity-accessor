package com.koracan.tea.ae;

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
}
