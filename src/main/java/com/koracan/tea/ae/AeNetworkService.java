package com.koracan.tea.ae;

import java.util.List;

import com.koracan.tea.model.Pos;

public final class AeNetworkService {

    private final AeNetworkReadAccess access;

    public AeNetworkService(AeNetworkReadAccess access) {
        if (access == null) throw new IllegalArgumentException("access must not be null");
        this.access = access;
    }

    public List<AeNetworkSummary> listNetworks() {
        return access.listNetworks();
    }

    public AeNetworkPage networkGet(AeNetworkGetRequest request) {
        AeNetworkView view = access.readNetwork(request.handle);
        AeTopologyQuery.Page page = AeTopologyQuery
            .query(view.nodes, request.scope, request.filter, request.offset, request.limit);
        return new AeNetworkPage(view, page);
    }

    public AeResolveResult networkResolve(AeNetworkResolveRequest request) {
        Pos pos = request.pos;
        return access.resolve(pos.dim, pos.x, pos.y, pos.z, request.side);
    }
}
