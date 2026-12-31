package com.koracan.tea.ae.craft;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

public final class CraftListResponse {

    public final List<CraftCpuInfo> cpus;
    public final List<CraftJobView> jobs;

    public CraftListResponse(List<CraftCpuInfo> cpus, List<CraftJobView> jobs) {
        this.cpus = cpus == null ? Collections.<CraftCpuInfo>emptyList()
            : Collections.unmodifiableList(new ArrayList<CraftCpuInfo>(cpus));
        this.jobs = jobs == null ? Collections.<CraftJobView>emptyList()
            : Collections.unmodifiableList(new ArrayList<CraftJobView>(jobs));
    }
}
