package com.koracan.tea.ae;

import com.google.gson.JsonObject;

/** Summary row returned by {@code ae.list}. */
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

    public JsonObject toJson() {
        JsonObject o = new JsonObject();
        o.addProperty("handle", handle);
        o.addProperty("powered", powered);
        o.addProperty("nodeCount", nodeCount);
        o.addProperty("itemTypes", itemTypes);
        o.addProperty("fluidTypes", fluidTypes);
        o.addProperty("craftingCpus", craftingCpus);
        o.addProperty("busyCpus", busyCpus);
        return o;
    }
}
