package com.koracan.tea.ae.patterns;

import com.koracan.tea.ae.DimBox;

public final class PatternListRequest {

    public final String handle;
    public final String provider;
    public final DimBox box;
    public final String query;
    public final int offset;
    public final int limit;

    public PatternListRequest(String handle, String provider, DimBox box, String query, int offset, int limit) {
        this.handle = handle == null ? "" : handle;
        this.provider = provider;
        this.box = box;
        this.query = query;
        this.offset = offset;
        this.limit = limit;
    }
}
