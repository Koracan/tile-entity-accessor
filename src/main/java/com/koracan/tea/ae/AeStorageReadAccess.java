package com.koracan.tea.ae;

public interface AeStorageReadAccess {

    AeStorageSnapshot snapshot(String networkHandle);
}
