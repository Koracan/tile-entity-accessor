package com.koracan.tea.ae.craft;

import com.koracan.tea.ae.ResourceStack;

public final class CraftOrderRequest {

    public final String handle;
    public final ResourceStack resource;
    public final long count;
    public final String cpu;

    public CraftOrderRequest(String handle, ResourceStack resource, long count, String cpu) {
        this.handle = handle == null ? "" : handle;
        this.resource = resource;
        this.count = count;
        this.cpu = cpu;
    }
}
