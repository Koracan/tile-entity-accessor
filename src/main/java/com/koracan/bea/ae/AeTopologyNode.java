package com.koracan.bea.ae;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import com.koracan.bea.model.Pos;

/** Pure-data description of one AE topology node for scoping, filtering, paging and JSON rendering. */
public final class AeTopologyNode {

    public final String handle;
    public final Pos pos;
    /** ForgeDirection ordinal for cable-bus parts, or -1 for a block tile. */
    public final int side;
    public final String type;
    public final String name;
    public final boolean active;
    public final boolean meetsChannel;
    public final List<String> flags;
    public final List<AeTopologyLink> links;

    public AeTopologyNode(String handle, Pos pos, int side, String type, String name, boolean active,
        boolean meetsChannel, List<String> flags, List<AeTopologyLink> links) {
        this.handle = handle == null ? "" : handle;
        this.pos = pos == null ? new Pos(0, 0, 0, 0) : pos;
        this.side = side;
        this.type = type == null ? "" : type;
        this.name = name == null ? "" : name;
        this.active = active;
        this.meetsChannel = meetsChannel;
        this.flags = flags == null ? Collections.<String>emptyList()
            : Collections.unmodifiableList(new ArrayList<String>(flags));
        this.links = links == null ? Collections.<AeTopologyLink>emptyList()
            : Collections.unmodifiableList(new ArrayList<AeTopologyLink>(links));
    }

    /** Direction name for ForgeDirection ordinals 0..5 (down/up/north/south/west/east), or null otherwise. */
    public static String sideName(int side) {
        switch (side) {
            case 0:
                return "down";
            case 1:
                return "up";
            case 2:
                return "north";
            case 3:
                return "south";
            case 4:
                return "west";
            case 5:
                return "east";
            default:
                return null;
        }
    }

    /** Parses a direction name to its ForgeDirection ordinal, or null when unknown. */
    public static Integer sideOrdinal(String name) {
        if (name == null) return null;
        String s = name.trim()
            .toLowerCase(java.util.Locale.ROOT);
        switch (s) {
            case "down":
                return Integer.valueOf(0);
            case "up":
                return Integer.valueOf(1);
            case "north":
                return Integer.valueOf(2);
            case "south":
                return Integer.valueOf(3);
            case "west":
                return Integer.valueOf(4);
            case "east":
                return Integer.valueOf(5);
            default:
                return null;
        }
    }
}
