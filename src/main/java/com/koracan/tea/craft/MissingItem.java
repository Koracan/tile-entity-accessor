package com.koracan.tea.craft;

import com.koracan.tea.model.ItemLookup;
import com.koracan.tea.model.ItemStackData;

public final class MissingItem {

    public final ItemStackData item;
    public final String ore;
    public final int count;

    public MissingItem(ItemStackData item, int count) {
        this.count = count;
        this.item = item == null ? new ItemStackData("unknown", 0, count, "", null, "") : item.withCount(count);
        this.ore = null;
    }

    private MissingItem(String ore, int count) {
        this.item = null;
        this.ore = ore;
        this.count = count;
    }

    public static MissingItem ore(String oreName, int count) {
        return new MissingItem(oreName, count);
    }

    @Override
    public String toString() {
        if (ore != null) return count + "x ore:" + ore;
        return count + "x " + ItemLookup.formatItem(item.item, item.meta);
    }
}
