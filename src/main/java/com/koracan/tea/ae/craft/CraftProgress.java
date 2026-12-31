package com.koracan.tea.ae.craft;

import com.koracan.tea.ae.ResourceStack;

public final class CraftProgress {

    public final Long usedBytes;
    public final Long startCount;
    public final Long remainingCount;
    public final ResourceStack finalOutput;

    public CraftProgress(Long usedBytes, Long startCount, Long remainingCount, ResourceStack finalOutput) {
        this.usedBytes = usedBytes;
        this.startCount = startCount;
        this.remainingCount = remainingCount;
        this.finalOutput = finalOutput;
    }
}
