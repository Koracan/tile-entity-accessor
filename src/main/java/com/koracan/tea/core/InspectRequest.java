package com.koracan.tea.core;

public final class InspectRequest {

    public final String handle;
    public final boolean includeNbt;

    public InspectRequest(String handle, boolean includeNbt) {
        this.handle = handle;
        this.includeNbt = includeNbt;
    }
}
