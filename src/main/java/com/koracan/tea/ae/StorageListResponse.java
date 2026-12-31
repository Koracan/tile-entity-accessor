package com.koracan.tea.ae;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

public final class StorageListResponse {

    public final List<AeStoredResource> resources;
    public final int matched;
    public final int itemTypes;
    public final int fluidTypes;
    public final Integer nextOffset;
    public final boolean includeNbt;

    public StorageListResponse(List<AeStoredResource> resources, int matched, int itemTypes, int fluidTypes,
        Integer nextOffset, boolean includeNbt) {
        this.resources = resources == null ? Collections.<AeStoredResource>emptyList()
            : Collections.unmodifiableList(new ArrayList<AeStoredResource>(resources));
        this.matched = matched;
        this.itemTypes = itemTypes;
        this.fluidTypes = fluidTypes;
        this.nextOffset = nextOffset;
        this.includeNbt = includeNbt;
    }
}
