package com.koracan.bea.ae.patterns;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import com.koracan.bea.model.Pos;

/** Snapshot of one AE interface pattern provider and its enabled pattern slots. */
public final class PatternProviderSnapshot {

    public final String networkHandle;
    public final String node;
    public final Pos pos;
    public final int side;
    public final String type;
    public final String name;
    public final int slotCount;
    public final List<PatternSlotSnapshot> slots;

    public PatternProviderSnapshot(String networkHandle, String node, Pos pos, int side, String type, String name,
        int slotCount, List<PatternSlotSnapshot> slots) {
        this.networkHandle = networkHandle == null ? "" : networkHandle;
        this.node = node == null ? "" : node;
        this.pos = pos == null ? new Pos(0, 0, 0, 0) : pos;
        this.side = side;
        this.type = type == null ? "" : type;
        this.name = name == null ? "" : name;
        this.slotCount = Math.max(0, slotCount);
        this.slots = slots == null ? Collections.<PatternSlotSnapshot>emptyList()
            : Collections.unmodifiableList(new ArrayList<PatternSlotSnapshot>(slots));
    }

    public int usedCount() {
        int used = 0;
        for (PatternSlotSnapshot slot : slots) {
            if (slot != null && slot.occupied) used++;
        }
        return used;
    }

    /** Returns the snapshot for an explicit slot index, or null when the index is outside the enabled slots. */
    public PatternSlotSnapshot slot(int index) {
        if (index < 0 || index >= slotCount) return null;
        for (PatternSlotSnapshot slot : slots) {
            if (slot != null && slot.slot == index) return slot;
        }
        return null;
    }
}
