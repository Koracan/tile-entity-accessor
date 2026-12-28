package com.koracan.bea.ae;

import com.google.gson.JsonObject;
import com.koracan.bea.model.ItemStackData;

/** Read-only snapshot of one AE crafting CPU. */
public final class AeCraftingCpuInfo {

    public final String name;
    public final boolean busy;
    public final int coProcessors;
    public final long availableStorage;
    /** Progress fields are only populated while the CPU is busy. */
    public final Long usedStorage;
    public final long startCount;
    public final long remainingCount;
    /** Last/final output stack, or null when unknown or empty. */
    public final ItemStackData finalOutput;

    public AeCraftingCpuInfo(String name, boolean busy, int coProcessors, long availableStorage, Long usedStorage,
        long startCount, long remainingCount, ItemStackData finalOutput) {
        this.name = name == null ? "" : name;
        this.busy = busy;
        this.coProcessors = coProcessors;
        this.availableStorage = availableStorage;
        this.usedStorage = usedStorage;
        this.startCount = startCount;
        this.remainingCount = remainingCount;
        this.finalOutput = finalOutput;
    }

    public JsonObject toJson(boolean includeNbt) {
        JsonObject o = new JsonObject();
        o.addProperty("name", name);
        o.addProperty("busy", busy);
        o.addProperty("coProcessors", coProcessors);
        o.addProperty("availableStorage", availableStorage);
        if (usedStorage != null) {
            o.addProperty("usedStorage", usedStorage.longValue());
            o.addProperty("startCount", startCount);
            o.addProperty("remainingCount", remainingCount);
        }
        if (finalOutput != null) {
            o.add("finalOutput", finalOutput.toJson(includeNbt));
        }
        return o;
    }
}
