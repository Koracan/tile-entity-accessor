package com.koracan.tea.core;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

public final class ItemCandidate {

    public final String item;
    public final int meta;
    public final String display;
    public final String displayZh;
    public final boolean hasNbt;
    public final List<String> ores;
    public final String match;

    public ItemCandidate(String item, int meta, String display, String displayZh, boolean hasNbt, List<String> ores,
        String match) {
        this.item = item;
        this.meta = meta;
        this.display = display;
        this.displayZh = displayZh;
        this.hasNbt = hasNbt;
        List<String> oreCopy = new ArrayList<String>();
        if (ores != null) {
            for (String ore : ores) {
                if (ore != null && !ore.isEmpty()) oreCopy.add(ore);
            }
        }
        this.ores = Collections.unmodifiableList(oreCopy);
        this.match = match;
    }
}
