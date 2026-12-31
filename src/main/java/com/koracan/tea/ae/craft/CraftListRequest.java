package com.koracan.tea.ae.craft;

public final class CraftListRequest {

    public final String handle;

    public CraftListRequest(String handle) {
        this.handle = handle == null ? "" : handle;
    }
}
