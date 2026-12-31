package com.koracan.tea.ae.config;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import com.koracan.tea.ae.ResourceStack;

public final class AePartUpdateRequest {

    public final String node;
    public final Map<String, String> settings;
    public final Integer priority;
    public final boolean hasFilterSlots;
    public final List<ResourceStack> filterSlots;
    public final boolean hasOreFilter;
    public final String oreFilter;
    public final AeLevelEmitterUpdate levelEmitter;

    public AePartUpdateRequest(String node, Map<String, String> settings, Integer priority, boolean hasFilterSlots,
        List<ResourceStack> filterSlots, boolean hasOreFilter, String oreFilter, AeLevelEmitterUpdate levelEmitter) {
        this.node = node == null ? "" : node;
        this.settings = settings == null ? null
            : Collections.unmodifiableMap(new LinkedHashMap<String, String>(settings));
        this.priority = priority;
        this.hasFilterSlots = hasFilterSlots;
        this.filterSlots = filterSlots == null ? null
            : Collections.unmodifiableList(new ArrayList<ResourceStack>(filterSlots));
        this.hasOreFilter = hasOreFilter;
        this.oreFilter = oreFilter;
        this.levelEmitter = levelEmitter;
    }
}
