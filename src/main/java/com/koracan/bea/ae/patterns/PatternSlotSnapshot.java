package com.koracan.bea.ae.patterns;

/** Snapshot of one pattern slot inside a provider's pattern inventory. */
public final class PatternSlotSnapshot {

    public final int slot;
    public final boolean occupied;
    public final PatternItemToken item;
    public final PatternViewData view;

    public PatternSlotSnapshot(int slot, boolean occupied, PatternItemToken item, PatternViewData view) {
        this.slot = slot;
        this.occupied = occupied && item != null;
        this.item = this.occupied ? item : null;
        this.view = this.occupied ? (view == null ? PatternViewData.invalid() : view) : null;
    }

    public static PatternSlotSnapshot empty(int slot) {
        return new PatternSlotSnapshot(slot, false, null, null);
    }
}
