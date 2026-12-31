package com.koracan.tea.ae.storage;

public final class StorageMoveResult {

    public final long moved;
    public final boolean dryRun;

    public StorageMoveResult(long moved, boolean dryRun) {
        this.moved = Math.max(0L, moved);
        this.dryRun = dryRun;
    }
}
