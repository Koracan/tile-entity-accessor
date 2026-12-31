package com.koracan.tea.ae.craft;

import com.koracan.tea.ae.ResourceStack;

public final class CraftCpuInfo {

    public final String id;
    public final String name;
    public final boolean busy;
    public final int coProcessors;
    public final long availableBytes;
    public final Long usedBytes;
    public final Long startCount;
    public final Long remainingCount;
    public final ResourceStack finalOutput;
    public final Long elapsedTicks;
    public final String craftingAllow;

    public CraftCpuInfo(String id, String name, boolean busy, int coProcessors, long availableBytes, Long usedBytes,
        Long startCount, Long remainingCount, ResourceStack finalOutput, Long elapsedTicks, String craftingAllow) {
        this.id = id == null ? "" : id;
        this.name = name == null ? "" : name;
        this.busy = busy;
        this.coProcessors = coProcessors;
        this.availableBytes = availableBytes;
        this.usedBytes = usedBytes;
        this.startCount = startCount;
        this.remainingCount = remainingCount;
        this.finalOutput = finalOutput;
        this.elapsedTicks = elapsedTicks;
        this.craftingAllow = craftingAllow;
    }
}
