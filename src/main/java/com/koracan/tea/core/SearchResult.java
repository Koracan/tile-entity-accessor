package com.koracan.tea.core;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

public final class SearchResult {

    public final List<SearchItem> results;
    public final Integer nextOffset;

    public SearchResult(List<SearchItem> results, Integer nextOffset) {
        this.results = Collections.unmodifiableList(new ArrayList<SearchItem>(results));
        this.nextOffset = nextOffset;
    }
}
