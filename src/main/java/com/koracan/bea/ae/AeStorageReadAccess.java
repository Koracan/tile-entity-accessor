package com.koracan.bea.ae;

/** Access seam for AE storage reads, fakeable in unit tests. Implementations throw BeaException on unknown handles. */
public interface AeStorageReadAccess {

    AeStorageSnapshot snapshot(String networkHandle);
}
