package com.koracan.tea.craft;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import com.koracan.tea.model.ItemStackData;

public final class CraftPlan {

    public final boolean feasible;
    public final List<CraftStep> steps;
    public final List<MissingItem> missing;
    public final ItemStackData target;
    public final int count;

    public CraftPlan(boolean feasible, List<CraftStep> steps, List<MissingItem> missing, ItemStackData target,
        int count) {
        this.feasible = feasible;
        this.steps = steps == null ? Collections.<CraftStep>emptyList()
            : Collections.unmodifiableList(new ArrayList<CraftStep>(steps));
        this.missing = missing == null ? Collections.<MissingItem>emptyList()
            : Collections.unmodifiableList(new ArrayList<MissingItem>(missing));
        this.target = target;
        this.count = count;
    }
}
