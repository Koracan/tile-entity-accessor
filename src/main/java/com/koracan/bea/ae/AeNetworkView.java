package com.koracan.bea.ae;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** Pure snapshot of one AE network used by {@link AeNetworkService} to render {@code ae.network.get}. */
public final class AeNetworkView {

    public final String handle;
    public final boolean powered;
    public final AeEnergyInfo energy;
    public final List<AeTopologyNode> nodes;

    public AeNetworkView(String handle, boolean powered, AeEnergyInfo energy, List<AeTopologyNode> nodes) {
        this.handle = handle == null ? "" : handle;
        this.powered = powered;
        this.energy = energy == null ? AeEnergyInfo.empty() : energy;
        this.nodes = nodes == null ? Collections.<AeTopologyNode>emptyList()
            : Collections.unmodifiableList(new ArrayList<AeTopologyNode>(nodes));
    }
}
