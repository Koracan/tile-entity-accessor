package com.koracan.tea.core;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import com.koracan.tea.model.ItemStackData;

public final class TransferResult {

    public final int moved;
    public final boolean dryRun;
    public final List<ItemStackData> items;
    public final int toCapacityLeft;

    public TransferResult(int moved, boolean dryRun, List<ItemStackData> items, int toCapacityLeft) {
        this.moved = moved;
        this.dryRun = dryRun;
        this.items = items == null ? Collections.<ItemStackData>emptyList()
            : Collections.unmodifiableList(new ArrayList<ItemStackData>(items));
        this.toCapacityLeft = toCapacityLeft;
    }
}
