package com.koracan.tea.core;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import com.koracan.tea.model.ItemQueryText;

public final class ResolveResult {

    public final ItemQueryText query;
    public final List<ItemCandidate> candidates;
    public final int total;
    public final Integer nextOffset;

    public ResolveResult(ItemQueryText query, List<ItemCandidate> candidates, int total, Integer nextOffset) {
        this.query = query == null ? ItemQueryText.empty() : query;
        this.candidates = Collections.unmodifiableList(new ArrayList<ItemCandidate>(candidates));
        this.total = total;
        this.nextOffset = nextOffset;
    }
}
