package com.koracan.tea.ae;

import java.util.List;

public interface AeNetworkReadAccess {

    List<AeNetworkSummary> listNetworks();

    AeNetworkView readNetwork(String networkHandle);

    AeResolveResult resolve(int dim, int x, int y, int z, Integer side);
}
