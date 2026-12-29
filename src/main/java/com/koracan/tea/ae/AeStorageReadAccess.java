package com.koracan.tea.ae;

/** Access seam for AE storage reads, fakeable in unit tests. Implementations throw TeaException on unknown handles. */
public interface AeStorageReadAccess {

    AeStorageSnapshot snapshot(String networkHandle);
}
