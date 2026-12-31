package com.koracan.tea.ae.patterns;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

public final class ProviderListResponse {

    public final List<PatternProviderSnapshot> providers;
    public final Integer nextOffset;

    public ProviderListResponse(List<PatternProviderSnapshot> providers, Integer nextOffset) {
        this.providers = providers == null ? Collections.<PatternProviderSnapshot>emptyList()
            : Collections.unmodifiableList(new ArrayList<PatternProviderSnapshot>(providers));
        this.nextOffset = nextOffset;
    }
}
