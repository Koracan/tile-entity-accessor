package com.koracan.tea.ae;

import com.koracan.tea.model.Pos;

import appeng.api.networking.IGrid;
import appeng.api.networking.IGridHost;
import appeng.api.networking.IGridNode;

/** Resolved reference to one AE grid node, including its stable handle and location. */
public final class AeNodeRef {

    public final String handle;
    public final Pos pos;
    public final int side;
    public final IGrid grid;
    public final IGridNode node;
    public final IGridHost machine;
    public final String type;
    public final String name;

    public AeNodeRef(String handle, Pos pos, int side, IGrid grid, IGridNode node, IGridHost machine, String type,
        String name) {
        this.handle = handle == null ? "" : handle;
        this.pos = pos == null ? new Pos(0, 0, 0, 0) : pos;
        this.side = side;
        this.grid = grid;
        this.node = node;
        this.machine = machine;
        this.type = type == null ? "" : type;
        this.name = name == null ? "" : name;
    }

    public AeNodeRef(Pos pos, int side, IGrid grid, IGridNode node, IGridHost machine, String type, String name) {
        this(
            AeHandles.nodeHandle(
                pos == null ? 0 : pos.dim,
                pos == null ? 0 : pos.x,
                pos == null ? 0 : pos.y,
                pos == null ? 0 : pos.z,
                side),
            pos,
            side,
            grid,
            node,
            machine,
            type,
            name);
    }
}
