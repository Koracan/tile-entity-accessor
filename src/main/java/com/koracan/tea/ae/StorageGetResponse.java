package com.koracan.tea.ae;

public final class StorageGetResponse {

    public final long stored;
    public final boolean craftable;

    public StorageGetResponse(long stored, boolean craftable) {
        this.stored = stored;
        this.craftable = craftable;
    }
}
