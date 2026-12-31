package com.koracan.tea.ae;

public final class AeNetworkSummary {

    public final String handle;
    public final boolean powered;
    public final int nodeCount;
    public final int itemTypes;
    public final int fluidTypes;
    public final int craftingCpus;
    public final int busyCpus;

    public AeNetworkSummary(String handle, boolean powered, int nodeCount, int itemTypes, int fluidTypes,
        int craftingCpus, int busyCpus) {
        this.handle = handle == null ? "" : handle;
        this.powered = powered;
        this.nodeCount = nodeCount;
        this.itemTypes = itemTypes;
        this.fluidTypes = fluidTypes;
        this.craftingCpus = craftingCpus;
        this.busyCpus = busyCpus;
    }
}
