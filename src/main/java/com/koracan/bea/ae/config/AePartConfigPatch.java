package com.koracan.bea.ae.config;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import com.google.gson.JsonObject;

/** Fully validated patch produced by {@link AePartPatchParser} and applied through {@link AePartConfigAccess}. */
public final class AePartConfigPatch {

    public final String node;
    public final Map<String, String> settings;
    public final Integer priority;
    public final boolean hasFilterSlots;
    public final List<FilterSlotSpec> filterSlots;
    public final boolean hasOreFilter;
    public final String oreFilter;
    public final AeLevelEmitterPatch levelEmitter;

    public static final class FilterSlotSpec {

        public final String path;
        /** Validated ResourceSpec JSON, or null for an empty slot. */
        public final JsonObject spec;

        public FilterSlotSpec(String path, JsonObject spec) {
            this.path = path == null ? "filterSlots" : path;
            this.spec = spec;
        }
    }

    public AePartConfigPatch(String node, Map<String, String> settings, Integer priority, boolean hasFilterSlots,
        List<FilterSlotSpec> filterSlots, boolean hasOreFilter, String oreFilter, AeLevelEmitterPatch levelEmitter) {
        this.node = node == null ? "" : node;
        this.settings = settings == null ? null
            : Collections.unmodifiableMap(new LinkedHashMap<String, String>(settings));
        this.priority = priority;
        this.hasFilterSlots = hasFilterSlots;
        this.filterSlots = !hasFilterSlots ? null
            : Collections.unmodifiableList(
                filterSlots == null ? new ArrayList<FilterSlotSpec>() : new ArrayList<FilterSlotSpec>(filterSlots));
        this.hasOreFilter = hasOreFilter;
        this.oreFilter = oreFilter;
        this.levelEmitter = levelEmitter;
    }

    public boolean hasChanges() {
        if (settings != null && !settings.isEmpty()) return true;
        if (priority != null) return true;
        if (hasFilterSlots) return true;
        if (hasOreFilter) return true;
        return levelEmitter != null && levelEmitter.hasChanges();
    }
}
