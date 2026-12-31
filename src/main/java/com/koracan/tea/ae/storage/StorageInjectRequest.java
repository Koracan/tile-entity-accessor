package com.koracan.tea.ae.storage;

import com.koracan.tea.ae.ResourceRef;

public final class StorageInjectRequest {

    public final String handle;
    public final StorageSelect from;
    public final ResourceRef resource;
    public final long count;
    public final boolean dryRun;

    public StorageInjectRequest(String handle, StorageSelect from, ResourceRef resource, long count, boolean dryRun) {
        this.handle = handle == null ? "" : handle;
        this.from = from;
        this.resource = resource;
        this.count = count;
        this.dryRun = dryRun;
    }
}
