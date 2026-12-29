package com.koracan.tea.ae;

import com.koracan.tea.model.Pos;

/** Pure node reference returned by {@code ae.network.resolve}. */
public final class AeResolvedNode {

    public final String handle;
    public final Pos pos;
    public final int side;
    public final String type;
    public final String name;

    public AeResolvedNode(String handle, Pos pos, int side, String type, String name) {
        this.handle = handle == null ? "" : handle;
        this.pos = pos == null ? new Pos(0, 0, 0, 0) : pos;
        this.side = side;
        this.type = type == null ? "" : type;
        this.name = name == null ? "" : name;
    }
}
