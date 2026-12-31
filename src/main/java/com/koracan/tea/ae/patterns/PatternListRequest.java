package com.koracan.tea.ae.patterns;

import com.koracan.tea.ae.DimBox;
import com.koracan.tea.model.ItemQueryText;

public final class PatternListRequest {

    public final String handle;
    public final String provider;
    public final DimBox box;
    public final ItemQueryText query;
    public final int offset;
    public final int limit;

    public PatternListRequest(String handle, String provider, DimBox box, ItemQueryText query, int offset, int limit) {
        this.handle = handle == null ? "" : handle;
        this.provider = provider;
        this.box = box;
        this.query = query;
        this.offset = offset;
        this.limit = limit;
    }

    public PatternListRequest(String handle, String provider, DimBox box, String query, int offset, int limit) {
        this(handle, provider, box, query == null ? null : ItemQueryText.of(query), offset, limit);
    }
}
