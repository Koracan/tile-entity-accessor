package com.koracan.tea.ae.config;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import com.google.gson.JsonObject;

/** Full read view of one AE node's configurable state. */
public final class AePartSnapshot {

    public final AePartIdentity identity;
    public final AePartCapabilities capabilities;
    public final Map<String, String> settings;
    public final Map<String, List<String>> settingOptions;
    public final Integer priority;
    public final List<JsonObject> filterSlots;
    public final String oreFilter;
    public final Map<String, Integer> upgrades;
    public final AeLevelEmitterView levelEmitter;

    public AePartSnapshot(AePartIdentity identity, AePartCapabilities capabilities, Map<String, String> settings,
        Map<String, List<String>> settingOptions, Integer priority, List<JsonObject> filterSlots, String oreFilter,
        Map<String, Integer> upgrades, AeLevelEmitterView levelEmitter) {
        if (identity == null) throw new IllegalArgumentException("identity must not be null");
        if (capabilities == null) throw new IllegalArgumentException("capabilities must not be null");
        this.identity = identity;
        this.capabilities = capabilities;
        this.settings = settings == null ? null
            : Collections.unmodifiableMap(new LinkedHashMap<String, String>(settings));
        this.settingOptions = copyOptions(settingOptions);
        this.priority = priority;
        this.filterSlots = filterSlots == null ? null
            : Collections.unmodifiableList(new ArrayList<JsonObject>(filterSlots));
        this.oreFilter = oreFilter;
        this.upgrades = upgrades == null ? null
            : Collections.unmodifiableMap(new LinkedHashMap<String, Integer>(upgrades));
        this.levelEmitter = levelEmitter;
    }

    private static Map<String, List<String>> copyOptions(Map<String, List<String>> options) {
        if (options == null) return null;
        Map<String, List<String>> copy = new LinkedHashMap<String, List<String>>();
        for (Map.Entry<String, List<String>> entry : options.entrySet()) {
            List<String> values = entry.getValue();
            copy.put(
                entry.getKey(),
                values == null ? Collections.<String>emptyList()
                    : Collections.unmodifiableList(new ArrayList<String>(values)));
        }
        return Collections.unmodifiableMap(copy);
    }
}
