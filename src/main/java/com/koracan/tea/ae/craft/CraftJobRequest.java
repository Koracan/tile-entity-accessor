package com.koracan.tea.ae.craft;

public final class CraftJobRequest {

    public final String jobId;

    public CraftJobRequest(String jobId) {
        this.jobId = jobId == null ? "" : jobId;
    }
}
