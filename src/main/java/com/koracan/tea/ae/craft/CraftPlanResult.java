package com.koracan.tea.ae.craft;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import com.koracan.tea.ae.ResourceStack;

public final class CraftPlanResult {

    public final Object job;
    public final boolean feasible;
    public final long bytes;
    public final String error;
    public final List<ResourceStack> plan;

    public CraftPlanResult(Object job, boolean feasible, long bytes, String error, List<ResourceStack> plan) {
        this.job = job;
        this.feasible = feasible;
        this.bytes = bytes;
        this.error = error == null || error.isEmpty() ? null : error;
        List<ResourceStack> copy = new ArrayList<ResourceStack>();
        if (plan != null) {
            for (ResourceStack entry : plan) {
                if (entry != null) copy.add(entry);
            }
        }
        this.plan = Collections.unmodifiableList(copy);
    }

    public static CraftPlanResult failure(Object job, String error) {
        return new CraftPlanResult(job, false, 0L, error, null);
    }
}
