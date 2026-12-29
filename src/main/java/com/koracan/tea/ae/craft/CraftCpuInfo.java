package com.koracan.tea.ae.craft;

import com.google.gson.JsonObject;

/** Snapshot of one AE crafting CPU on a network. */
public final class CraftCpuInfo {

    public final String id;
    public final String name;
    public final boolean busy;
    public final int coProcessors;
    public final long availableBytes;
    public final Long usedBytes;
    public final Long startCount;
    public final Long remainingCount;
    public final JsonObject finalOutput;
    public final Long elapsedTicks;
    public final String craftingAllow;

    public CraftCpuInfo(String id, String name, boolean busy, int coProcessors, long availableBytes, Long usedBytes,
        Long startCount, Long remainingCount, JsonObject finalOutput, Long elapsedTicks, String craftingAllow) {
        this.id = id == null ? "" : id;
        this.name = name == null ? "" : name;
        this.busy = busy;
        this.coProcessors = coProcessors;
        this.availableBytes = availableBytes;
        this.usedBytes = usedBytes;
        this.startCount = startCount;
        this.remainingCount = remainingCount;
        this.finalOutput = finalOutput == null ? null : CraftJson.copy(finalOutput);
        this.elapsedTicks = elapsedTicks;
        this.craftingAllow = craftingAllow;
    }

    public JsonObject toJson() {
        JsonObject out = new JsonObject();
        out.addProperty("id", id);
        out.addProperty("name", name);
        out.addProperty("busy", busy);
        out.addProperty("coProcessors", coProcessors);
        out.addProperty("availableBytes", availableBytes);
        if (usedBytes != null) out.addProperty("usedBytes", usedBytes.longValue());
        if (startCount != null) out.addProperty("startCount", startCount.longValue());
        if (remainingCount != null) out.addProperty("remainingCount", remainingCount.longValue());
        if (finalOutput != null) out.add("finalOutput", CraftJson.copy(finalOutput));
        if (elapsedTicks != null) out.addProperty("elapsedTicks", elapsedTicks.longValue());
        if (craftingAllow != null) out.addProperty("craftingAllow", craftingAllow);
        return out;
    }
}
