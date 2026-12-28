package com.koracan.bea.ae;

import com.google.gson.JsonObject;

/** Summary row returned by {@code ae.list}. */
public final class AeNetworkSummary {

    public final String handle;
    public final int nodeCount;
    public final boolean powered;
    public final int storageTypes;
    public final int craftingCpus;
    public final int busyCpus;

    public AeNetworkSummary(String handle, int nodeCount, boolean powered, int storageTypes, int craftingCpus,
        int busyCpus) {
        this.handle = handle == null ? "" : handle;
        this.nodeCount = nodeCount;
        this.powered = powered;
        this.storageTypes = storageTypes;
        this.craftingCpus = craftingCpus;
        this.busyCpus = busyCpus;
    }

    public JsonObject toJson() {
        JsonObject o = new JsonObject();
        o.addProperty("handle", handle);
        o.addProperty("nodeCount", nodeCount);
        o.addProperty("powered", powered);
        o.addProperty("storageTypes", storageTypes);
        o.addProperty("craftingCpus", craftingCpus);
        o.addProperty("busyCpus", busyCpus);
        return o;
    }
}
