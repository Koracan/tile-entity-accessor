package com.koracan.tea.ae;

import com.koracan.tea.model.Pos;

public final class AeNetworkResolveRequest {

    public final Pos pos;
    public final Integer side;

    public AeNetworkResolveRequest(Pos pos, Integer side) {
        this.pos = pos;
        this.side = side;
    }
}
