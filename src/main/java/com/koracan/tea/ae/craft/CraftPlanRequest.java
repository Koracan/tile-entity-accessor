package com.koracan.tea.ae.craft;

import com.koracan.tea.ae.ResourceStack;

public final class CraftPlanRequest {

    public final String handle;
    public final ResourceStack resource;
    public final long count;

    public CraftPlanRequest(String handle, ResourceStack resource, long count) {
        this.handle = handle == null ? "" : handle;
        this.resource = resource;
        this.count = count;
    }
}
