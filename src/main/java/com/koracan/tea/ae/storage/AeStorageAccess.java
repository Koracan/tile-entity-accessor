package com.koracan.tea.ae.storage;

import com.koracan.tea.ae.AeStoredResource;
import com.koracan.tea.ae.ResourceRef;

public interface AeStorageAccess {

    void checkNetwork(String networkHandle);

    AeStoredResource simulateExtract(String networkHandle, ResourceRef key, long maxAmount);

    AeStoredResource extract(String networkHandle, AeStoredResource stack, long amount);

    long simulateInject(String networkHandle, AeStoredResource stack, long amount);

    long inject(String networkHandle, AeStoredResource stack, long amount);
}
