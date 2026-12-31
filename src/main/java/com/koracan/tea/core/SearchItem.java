package com.koracan.tea.core;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import com.koracan.tea.model.ItemStackData;
import com.koracan.tea.model.MachineState;
import com.koracan.tea.model.Pos;

public final class SearchItem {

    public final String handle;
    public final String kind;
    public final String name;
    public final Pos pos;
    public final MachineState machine;
    public final List<ItemStackData> matches;
    public final List<ItemStackData> items;

    public SearchItem(String handle, String kind, String name, Pos pos, MachineState machine,
        List<ItemStackData> matches, List<ItemStackData> items) {
        this.handle = handle;
        this.kind = kind;
        this.name = name;
        this.pos = pos;
        this.machine = machine;
        this.matches = matches == null ? null : Collections.unmodifiableList(new ArrayList<ItemStackData>(matches));
        this.items = items == null ? null : Collections.unmodifiableList(new ArrayList<ItemStackData>(items));
    }
}
