package com.koracan.tea.ae.patterns;

import com.koracan.tea.core.SlotSelector;

public final class PatternRemoveRequest {

    public final String provider;
    public final int slot;
    public final SlotSelector target;

    public PatternRemoveRequest(String provider, int slot, SlotSelector target) {
        this.provider = provider == null ? "" : provider;
        this.slot = slot;
        this.target = target;
    }
}
