package com.koracan.bea.ae.config;

import java.util.List;

/**
 * Access seam for AE part configuration, fakeable in unit tests. Implementations throw
 * {@link com.koracan.bea.model.BeaException} with UNKNOWN_HANDLE for unknown network/node handles and UNSUPPORTED
 * when a live host no longer provides a requested capability.
 */
public interface AePartConfigAccess {

    List<AePartSummary> listParts(String networkHandle);

    AePartSnapshot readPart(String nodeHandle);

    void applyPatch(AePartConfigPatch patch);
}
