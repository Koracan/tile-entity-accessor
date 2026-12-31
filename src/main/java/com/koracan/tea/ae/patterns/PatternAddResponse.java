package com.koracan.tea.ae.patterns;

public final class PatternAddResponse {

    public final String provider;
    public final int slot;
    public final PatternViewData view;

    public PatternAddResponse(String provider, int slot, PatternViewData view) {
        this.provider = provider == null ? "" : provider;
        this.slot = slot;
        this.view = view;
    }
}
