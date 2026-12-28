package com.koracan.bea.ae.craft;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import com.google.gson.JsonObject;

/** Result of an AE crafting simulation (plan calculation), ready for response rendering or job submission. */
public final class CraftPlanResult {

    /** Opaque production handle (the AE ICraftingJob); fakeable in unit tests. */
    public final Object job;
    public final boolean feasible;
    public final long bytes;
    public final String error;
    public final List<JsonObject> plan;

    public CraftPlanResult(Object job, boolean feasible, long bytes, String error, List<JsonObject> plan) {
        this.job = job;
        this.feasible = feasible;
        this.bytes = bytes;
        this.error = error == null || error.isEmpty() ? null : error;
        List<JsonObject> copy = new ArrayList<JsonObject>();
        if (plan != null) {
            for (JsonObject entry : plan) {
                if (entry != null) copy.add(CraftJson.copy(entry));
            }
        }
        this.plan = Collections.unmodifiableList(copy);
    }

    public static CraftPlanResult failure(Object job, String error) {
        return new CraftPlanResult(job, false, 0L, error, null);
    }
}
