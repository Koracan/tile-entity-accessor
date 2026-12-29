package com.koracan.tea.model;

import java.util.List;
import java.util.Optional;

/**
 * Seam between pure services and the live Minecraft world. All methods must be called on the server tick thread.
 */
public interface WorldGateway {

    /** Current server game time in ticks. */
    long gameTime();

    /**
     * All loaded top-level containers and machines across all dimensions. Hatches/buses are not listed separately;
     * they are reachable through their multiblock's handle.
     */
    List<ContainerRef> listLoaded();

    /** Opens a container/machine by handle. Throws TeaException(UNKNOWN_HANDLE / NOT_LOADED). */
    ContainerAccess open(String handle) throws TeaException;

    Optional<ContainerAccess> openIfPresent(String handle);
}
