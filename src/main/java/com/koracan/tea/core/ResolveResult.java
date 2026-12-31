package com.koracan.tea.core;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

public final class ResolveResult {

    public final String query;
    public final List<ItemCandidate> candidates;
    public final int total;
    public final Integer nextOffset;

    public ResolveResult(String query, List<ItemCandidate> candidates, int total, Integer nextOffset) {
        this.query = query;
        this.candidates = Collections.unmodifiableList(new ArrayList<ItemCandidate>(candidates));
        this.total = total;
        this.nextOffset = nextOffset;
    }
}
