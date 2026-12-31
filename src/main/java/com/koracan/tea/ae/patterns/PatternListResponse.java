package com.koracan.tea.ae.patterns;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

public final class PatternListResponse {

    public final List<PatternListEntry> entries;
    public final Integer nextOffset;

    public PatternListResponse(List<PatternListEntry> entries, Integer nextOffset) {
        this.entries = entries == null ? Collections.<PatternListEntry>emptyList()
            : Collections.unmodifiableList(new ArrayList<PatternListEntry>(entries));
        this.nextOffset = nextOffset;
    }
}
