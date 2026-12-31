package com.koracan.tea.ae;

import com.koracan.tea.model.Pos;

public final class AeTopologyLink {

    public final String to;
    public final Pos pos;

    public final int side;

    public final Integer channels;

    public AeTopologyLink(String to, Pos pos, int side, Integer channels) {
        this.to = to == null ? "" : to;
        this.pos = pos == null ? new Pos(0, 0, 0, 0) : pos;
        this.side = side;
        this.channels = channels;
    }
}
