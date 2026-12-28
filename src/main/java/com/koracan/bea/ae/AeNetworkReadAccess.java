package com.koracan.bea.ae;

import java.util.List;

/** Access seam for AE topology reads, fakeable in unit tests. Unknown handles throw BeaException. */
public interface AeNetworkReadAccess {

    List<AeNetworkSummary> listNetworks();

    AeNetworkView readNetwork(String networkHandle);

    AeResolveResult resolve(int dim, int x, int y, int z, Integer side);
}
