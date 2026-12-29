package com.koracan.tea.ae.craft;

import com.google.gson.JsonObject;

/** Progress snapshot of a crafting job taken from the AE CPU APIs while the job is still current. */
public final class CraftProgress {

    public final Long usedBytes;
    public final Long startCount;
    public final Long remainingCount;
    public final JsonObject finalOutput;

    public CraftProgress(Long usedBytes, Long startCount, Long remainingCount, JsonObject finalOutput) {
        this.usedBytes = usedBytes;
        this.startCount = startCount;
        this.remainingCount = remainingCount;
        this.finalOutput = finalOutput == null ? null : CraftJson.copy(finalOutput);
    }

    public JsonObject toJson() {
        JsonObject out = new JsonObject();
        if (usedBytes != null) out.addProperty("usedBytes", usedBytes.longValue());
        if (startCount != null) out.addProperty("startCount", startCount.longValue());
        if (remainingCount != null) out.addProperty("remainingCount", remainingCount.longValue());
        if (finalOutput != null) out.add("finalOutput", CraftJson.copy(finalOutput));
        return out;
    }
}
