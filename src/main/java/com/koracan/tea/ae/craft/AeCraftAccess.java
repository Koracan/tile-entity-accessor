package com.koracan.tea.ae.craft;

import java.util.List;

public interface AeCraftAccess {

    void beginSimulation(String networkHandle, CraftTarget target, CraftSimulationCallback callback);

    CraftSubmission submit(String networkHandle, CraftPlanResult simulation, String cpuHandle,
        CraftJobListener listener);

    List<CraftCpuInfo> cpus(String networkHandle);
}
