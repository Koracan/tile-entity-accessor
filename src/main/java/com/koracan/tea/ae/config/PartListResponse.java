package com.koracan.tea.ae.config;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

public final class PartListResponse {

    public final List<AePartSummary> parts;
    public final Integer nextOffset;

    public PartListResponse(List<AePartSummary> parts, Integer nextOffset) {
        this.parts = parts == null ? Collections.<AePartSummary>emptyList()
            : Collections.unmodifiableList(new ArrayList<AePartSummary>(parts));
        this.nextOffset = nextOffset;
    }
}
