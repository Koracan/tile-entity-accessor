package com.koracan.tea.ae;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** Pure result of resolving an AE node at a block position. */
public final class AeResolveResult {

    public final String handle;
    public final List<AeResolvedNode> nodes;

    public AeResolveResult(String handle, List<AeResolvedNode> nodes) {
        this.handle = handle == null ? "" : handle;
        this.nodes = nodes == null ? Collections.<AeResolvedNode>emptyList()
            : Collections.unmodifiableList(new ArrayList<AeResolvedNode>(nodes));
    }
}
