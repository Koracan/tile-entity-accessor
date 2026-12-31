package com.koracan.tea.ae.craft;

import com.koracan.tea.ae.ResourceStack;

public final class CraftJobView {

    public final String jobId;
    public final String handle;
    public final CraftJobState state;
    public final ResourceStack resource;
    public final long count;
    public final CraftCpuInfo cpu;
    public final long startedTick;
    public final CraftProgress progress;
    public final String error;

    public CraftJobView(String jobId, String handle, CraftJobState state, ResourceStack resource, long count,
        CraftCpuInfo cpu, long startedTick, CraftProgress progress, String error) {
        this.jobId = jobId == null ? "" : jobId;
        this.handle = handle == null ? "" : handle;
        this.state = state == null ? CraftJobState.RUNNING : state;
        this.resource = resource;
        this.count = count;
        this.cpu = cpu;
        this.startedTick = startedTick;
        this.progress = progress;
        this.error = error == null || error.isEmpty() ? null : error;
    }
}
