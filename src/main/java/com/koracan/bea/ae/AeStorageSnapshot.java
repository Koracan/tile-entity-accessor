package com.koracan.bea.ae;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** Pure snapshot of stored resources of one AE network, split into item and fluid channels. */
public final class AeStorageSnapshot {

    public final List<AeStoredResource> items;
    public final List<AeStoredResource> fluids;

    public AeStorageSnapshot(List<AeStoredResource> items, List<AeStoredResource> fluids) {
        this.items = items == null ? Collections.<AeStoredResource>emptyList()
            : Collections.unmodifiableList(new ArrayList<AeStoredResource>(items));
        this.fluids = fluids == null ? Collections.<AeStoredResource>emptyList()
            : Collections.unmodifiableList(new ArrayList<AeStoredResource>(fluids));
    }

    public static AeStorageSnapshot empty() {
        return new AeStorageSnapshot(null, null);
    }
}
