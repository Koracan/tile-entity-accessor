package com.koracan.tea.ae;

public final class AeNetworkGetRequest {

    public final String handle;
    public final AeTopologyScope scope;
    public final AeTopologyFilter filter;
    public final int offset;
    public final int limit;

    public AeNetworkGetRequest(String handle, AeTopologyScope scope, AeTopologyFilter filter, int offset, int limit) {
        this.handle = handle == null ? "" : handle;
        this.scope = scope;
        this.filter = filter;
        this.offset = offset;
        this.limit = limit;
    }
}
