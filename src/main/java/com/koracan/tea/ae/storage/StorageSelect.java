package com.koracan.tea.ae.storage;

public final class StorageSelect {

    public final String handle;
    public final Integer slot;
    public final Integer port;
    public final String role;
    public final String owner;

    public StorageSelect(String handle, Integer slot, Integer port, String role, String owner) {
        this.handle = handle == null ? "" : handle;
        this.slot = slot;
        this.port = port;
        this.role = role;
        this.owner = owner;
    }
}
