package com.koracan.tea.ae;

import com.koracan.tea.model.Pos;

public final class AeTopologyScope {

    public final String kind;
    public final DimBox box;
    public final Pos aroundPos;
    public final Integer radius;
    public final Integer hops;
    public final String fromNode;
    public final int fromHops;

    private AeTopologyScope(String kind, DimBox box, Pos aroundPos, Integer radius, Integer hops, String fromNode,
        int fromHops) {
        this.kind = kind;
        this.box = box;
        this.aroundPos = aroundPos;
        this.radius = radius;
        this.hops = hops;
        this.fromNode = fromNode;
        this.fromHops = fromHops;
    }

    public static AeTopologyScope all() {
        return new AeTopologyScope("all", null, null, null, null, null, 0);
    }

    public static AeTopologyScope box(DimBox box) {
        return new AeTopologyScope("box", box, null, null, null, null, 0);
    }

    public static AeTopologyScope around(Pos pos, Integer radius, Integer hops) {
        return new AeTopologyScope("around", null, pos, radius, hops, null, 0);
    }

    public static AeTopologyScope from(String node, int hops) {
        return new AeTopologyScope("from", null, null, null, null, node, hops);
    }
}
