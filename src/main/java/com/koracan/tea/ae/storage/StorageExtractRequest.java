package com.koracan.tea.ae.storage;

import com.koracan.tea.ae.ResourceRef;

public final class StorageExtractRequest {

    public final String handle;
    public final ResourceRef resource;
    public final long count;
    public final StorageSelect to;
    public final boolean dryRun;

    public StorageExtractRequest(String handle, ResourceRef resource, long count, StorageSelect to, boolean dryRun) {
        this.handle = handle == null ? "" : handle;
        this.resource = resource;
        this.count = count;
        this.to = to;
        this.dryRun = dryRun;
    }
}
