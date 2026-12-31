package com.koracan.tea.core;

public final class ResolveRequest {

    public final String query;
    public final int limit;
    public final int offset;

    public ResolveRequest(String query, int limit, int offset) {
        this.query = query;
        this.limit = limit;
        this.offset = offset;
    }
}
