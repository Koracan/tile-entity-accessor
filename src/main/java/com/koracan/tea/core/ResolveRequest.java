package com.koracan.tea.core;

import com.koracan.tea.model.ItemQueryText;

public final class ResolveRequest {

    public final ItemQueryText query;
    public final int limit;
    public final int offset;

    public ResolveRequest(ItemQueryText query, int limit, int offset) {
        this.query = query == null ? ItemQueryText.empty() : query;
        this.limit = limit;
        this.offset = offset;
    }

    public ResolveRequest(String externalQuery, int limit, int offset) {
        this(ItemQueryText.of(externalQuery), limit, offset);
    }
}
