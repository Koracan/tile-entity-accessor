package com.koracan.tea.ae;

public final class AeTopologyFilter {

    public final String type;
    public final String name;
    public final Boolean active;
    public final Boolean meetsChannel;

    public AeTopologyFilter(String type, String name, Boolean active, Boolean meetsChannel) {
        this.type = type;
        this.name = name;
        this.active = active;
        this.meetsChannel = meetsChannel;
    }

    public static AeTopologyFilter none() {
        return new AeTopologyFilter(null, null, null, null);
    }
}
