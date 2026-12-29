package com.koracan.tea.ae.storage;

import com.koracan.tea.ae.AeStoredResource;

/**
 * Narrow access seam between the pure AE storage move service and AE2's storage monitors. Implementations resolve the
 * network handle on every call (throwing TeaException for unknown handles) and use only AE's IMEInventory
 * SIMULATE/MODULATE operations with the unrestricted system action source. All methods run on the server tick thread.
 */
public interface AeStorageAccess {

    /** Resolves a network handle; throws TeaException UNKNOWN_HANDLE/NOT_LOADED when it cannot be opened. */
    void checkNetwork(String networkHandle);

    /**
     * Simulates extracting up to maxAmount of the resource identified by key. Returns the full stored stack data with
     * the extractable count (never more than maxAmount), or null when nothing can be extracted. Never mutates.
     */
    AeStoredResource simulateExtract(String networkHandle, AeStorageKey key, long maxAmount);

    /**
     * Extracts up to amount of the resource described by stack (full item NBT / fluid identity preserved). Returns the
     * extracted stack with the actual count, or null when nothing was extracted. Mutates on success.
     */
    AeStoredResource extract(String networkHandle, AeStoredResource stack, long amount);

    /** Simulates injecting up to amount of stack into AE storage; returns the accepted amount. Never mutates. */
    long simulateInject(String networkHandle, AeStoredResource stack, long amount);

    /** Injects up to amount of stack into AE storage; returns the accepted amount. Mutates on success. */
    long inject(String networkHandle, AeStoredResource stack, long amount);
}
