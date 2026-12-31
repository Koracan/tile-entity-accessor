package com.koracan.tea.craft;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import com.koracan.tea.model.ItemLookup;
import com.koracan.tea.model.ItemStackData;

/** One recipe input: a number of items, each of which may be any of the listed patterns (ore dictionary). */
public final class Ingredient {

    public final List<ItemPattern> options;
    public final int count;
    /** False for catalysts/molds that are required but not consumed by the recipe. */
    public final boolean consumed;

    public Ingredient(List<ItemPattern> options, int count) {
        this(options, count, true);
    }

    public Ingredient(List<ItemPattern> options, int count, boolean consumed) {
        if (options == null || options.isEmpty()) throw new IllegalArgumentException("options must not be empty");
        if (count <= 0) throw new IllegalArgumentException("count must be positive");
        this.options = Collections.unmodifiableList(new ArrayList<ItemPattern>(options));
        this.count = count;
        this.consumed = consumed;
    }

    public Ingredient(ItemPattern option, int count) {
        this(Collections.singletonList(option), count);
    }

    public Ingredient(ItemPattern option, int count, boolean consumed) {
        this(Collections.singletonList(option), count, consumed);
    }

    public static Ingredient of(int count, ItemPattern... options) {
        List<ItemPattern> list = new ArrayList<ItemPattern>();
        Collections.addAll(list, options);
        return new Ingredient(list, count);
    }

    public boolean matches(ItemStackData stack, ItemLookup lookup) {
        for (ItemPattern p : options) {
            if (p.matches(stack, lookup)) return true;
        }
        return false;
    }

    @Override
    public String toString() {
        return count + "x " + options;
    }
}
