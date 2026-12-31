package com.koracan.tea.ae.patterns;

import com.koracan.tea.ae.DimBox;

public final class ProviderListRequest {

    public final String handle;
    public final DimBox box;
    public final int offset;
    public final int limit;

    public ProviderListRequest(String handle, DimBox box, int offset, int limit) {
        this.handle = handle == null ? "" : handle;
        this.box = box;
        this.offset = offset;
        this.limit = limit;
    }
}
