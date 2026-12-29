package com.koracan.tea.ae.craft;

/** Result of submitting a feasible crafting job to AE. */
public final class CraftSubmission {

    public final String jobId;
    public final CraftCpuInfo cpu;
    public final CraftJobHandle handle;

    public CraftSubmission(String jobId, CraftCpuInfo cpu, CraftJobHandle handle) {
        this.jobId = jobId;
        this.cpu = cpu;
        this.handle = handle;
    }
}
