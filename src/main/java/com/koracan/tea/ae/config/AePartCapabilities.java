package com.koracan.tea.ae.config;

public final class AePartCapabilities {

    public final boolean settings;
    public final boolean priority;
    public final boolean filter;
    public final boolean oreFilter;
    public final boolean levelEmitter;
    public final boolean patternProvider;

    public AePartCapabilities(boolean settings, boolean priority, boolean filter, boolean oreFilter,
        boolean levelEmitter, boolean patternProvider) {
        this.settings = settings;
        this.priority = priority;
        this.filter = filter;
        this.oreFilter = oreFilter;
        this.levelEmitter = levelEmitter;
        this.patternProvider = patternProvider;
    }

    public boolean any() {
        return settings || priority || filter || oreFilter || levelEmitter || patternProvider;
    }
}
