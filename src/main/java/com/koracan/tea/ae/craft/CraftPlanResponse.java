package com.koracan.tea.ae.craft;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import com.koracan.tea.ae.ResourceStack;

public final class CraftPlanResponse {

    public final ResourceStack resource;
    public final long count;
    public final boolean feasible;
    public final long bytes;
    public final String error;
    public final List<ResourceStack> plan;

    public CraftPlanResponse(ResourceStack resource, long count, boolean feasible, long bytes, String error,
        List<ResourceStack> plan) {
        this.resource = resource;
        this.count = count;
        this.feasible = feasible;
        this.bytes = bytes;
        this.error = error == null || error.isEmpty() ? null : error;
        this.plan = plan == null ? Collections.<ResourceStack>emptyList()
            : Collections.unmodifiableList(new ArrayList<ResourceStack>(plan));
    }
}
