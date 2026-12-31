package com.koracan.tea.ae.patterns;

public final class PatternAddRequest {

    public final String provider;
    public final Integer slot;
    public final boolean replace;
    public final PatternSpecData spec;

    public PatternAddRequest(String provider, Integer slot, boolean replace, PatternSpecData spec) {
        this.provider = provider == null ? "" : provider;
        this.slot = slot;
        this.replace = replace;
        this.spec = spec;
    }
}
