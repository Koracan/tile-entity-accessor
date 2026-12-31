package com.koracan.tea.ae;

public final class StorageGetRequest {

    public final String handle;
    public final ResourceRef resource;

    public StorageGetRequest(String handle, ResourceRef resource) {
        this.handle = handle == null ? "" : handle;
        this.resource = resource;
    }
}
