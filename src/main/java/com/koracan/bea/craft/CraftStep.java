package com.koracan.bea.craft;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import com.koracan.bea.model.ItemStackData;

/** One planned craft: execute {@link #recipe} {@link #crafts} times. */
public final class CraftStep {

    public final RecipeDef recipe;
    public final int crafts;
    /** Concrete items consumed by this step (counts already multiplied by crafts). */
    public final List<ItemStackData> consumes;
    /** Concrete items produced by this step (counts already multiplied by crafts). */
    public final List<ItemStackData> produces;

    public CraftStep(RecipeDef recipe, int crafts, List<ItemStackData> consumes, List<ItemStackData> produces) {
        this.recipe = recipe;
        this.crafts = crafts;
        this.consumes = consumes == null ? Collections.<ItemStackData>emptyList()
            : Collections.unmodifiableList(new ArrayList<ItemStackData>(consumes));
        this.produces = produces == null ? Collections.<ItemStackData>emptyList()
            : Collections.unmodifiableList(new ArrayList<ItemStackData>(produces));
    }

    @Override
    public String toString() {
        return recipe.id + " x" + crafts;
    }
}
