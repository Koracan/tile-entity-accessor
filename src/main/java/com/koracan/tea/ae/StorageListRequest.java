package com.koracan.tea.ae;

public final class StorageListRequest {

    public final String handle;
    public final String channel;
    public final String query;
    public final String sort;
    public final int offset;
    public final int limit;
    public final boolean includeNbt;

    public StorageListRequest(String handle, String channel, String query, String sort, int offset, int limit,
        boolean includeNbt) {
        this.handle = handle == null ? "" : handle;
        this.channel = channel == null ? "all" : channel;
        this.query = query;
        this.sort = sort == null ? "name" : sort;
        this.offset = offset;
        this.limit = limit;
        this.includeNbt = includeNbt;
    }
}
