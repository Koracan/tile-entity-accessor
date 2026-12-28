package com.koracan.bea.ae.config;

import com.koracan.bea.model.Pos;

/** Stable identity of one AE grid node exposed by the part configuration methods. */
public final class AePartIdentity {

    public final String handle;
    public final String network;
    public final Pos pos;
    public final int side;
    public final String type;
    public final String name;

    public AePartIdentity(String handle, String network, Pos pos, int side, String type, String name) {
        this.handle = handle == null ? "" : handle;
        this.network = network == null ? "" : network;
        this.pos = pos == null ? new Pos(0, 0, 0, 0) : pos;
        this.side = side;
        this.type = type == null ? "" : type;
        this.name = name == null ? "" : name;
    }
}
