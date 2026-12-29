package com.koracan.tea.ae.craft;

import java.util.List;

/**
 * Small access seam between the AE crafting service and AE2. All calls happen on the server tick thread. Production
 * implementation: {@link Ae2CraftAccess}; unit tests use a fake.
 */
public interface AeCraftAccess {

    /**
     * Starts a tick-scheduled crafting simulation for {@code target}. The callback is invoked later on the server
     * tick thread. Unknown network handles throw {@code TeaException(-32000)} synchronously.
     */
    void beginSimulation(String networkHandle, CraftTarget target, CraftSimulationCallback callback);

    /**
     * Submits a feasible simulation to the network, optionally targeting a CPU handle. Throws {@code TeaException}
     * with {@code -32000} for an unknown CPU, {@code -32003} when no CPU can accept the job.
     */
    CraftSubmission submit(String networkHandle, CraftPlanResult simulation, String cpuHandle,
        CraftJobListener listener);

    /** Live CPU list of the network in any order; the service sorts it deterministically. */
    List<CraftCpuInfo> cpus(String networkHandle);
}
