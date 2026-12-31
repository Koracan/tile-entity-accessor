package com.koracan.tea.ae.craft;

import com.koracan.tea.ae.ResourceStack;

public final class CraftOrderResponse {

    public final String jobId;
    public final CraftCpuInfo cpu;
    public final ResourceStack resource;
    public final long count;

    public CraftOrderResponse(String jobId, CraftCpuInfo cpu, ResourceStack resource, long count) {
        this.jobId = jobId == null ? "" : jobId;
        this.cpu = cpu;
        this.resource = resource;
        this.count = count;
    }
}
