package com.koracan.bea.ae;

import com.koracan.bea.model.Pos;

/** Pure-data description of one directed edge from a node to its neighbour. */
public final class AeTopologyLink {

    public final String to;
    public final Pos pos;
    /** Target node side ordinal (-1 for a block tile) or -1 when unknown. */
    public final int side;
    /** Used channels when reported by AE, otherwise null. */
    public final Integer channels;

    public AeTopologyLink(String to, Pos pos, int side, Integer channels) {
        this.to = to == null ? "" : to;
        this.pos = pos == null ? new Pos(0, 0, 0, 0) : pos;
        this.side = side;
        this.channels = channels;
    }
}
