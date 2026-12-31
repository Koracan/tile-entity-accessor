package com.koracan.tea.ae.patterns;

public final class PatternListEntry {

    public final String provider;
    public final int slot;
    public final PatternViewData view;

    public PatternListEntry(String provider, int slot, PatternViewData view) {
        this.provider = provider == null ? "" : provider;
        this.slot = slot;
        this.view = view;
    }
}
