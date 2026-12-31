package com.koracan.tea.core;

import com.koracan.tea.model.ItemQueryText;

public final class SearchRequest {

    public final String kind;
    public final Integer dim;
    public final int[] boxMin;
    public final int[] boxMax;
    public final ItemQueryText item;
    public final String name;
    public final boolean summary;
    public final int limit;
    public final int offset;

    public SearchRequest(String kind, Integer dim, int[] boxMin, int[] boxMax, ItemQueryText item, String name,
        boolean summary, int limit, int offset) {
        this.kind = kind;
        this.dim = dim;
        this.boxMin = boxMin == null ? null : new int[] { boxMin[0], boxMin[1], boxMin[2] };
        this.boxMax = boxMax == null ? null : new int[] { boxMax[0], boxMax[1], boxMax[2] };
        this.item = item;
        this.name = name;
        this.summary = summary;
        this.limit = limit;
        this.offset = offset;
    }

    public SearchRequest(String kind, Integer dim, int[] boxMin, int[] boxMax, String item, String name,
        boolean summary, int limit, int offset) {
        this(kind, dim, boxMin, boxMax, item == null ? null : ItemQueryText.of(item), name, summary, limit, offset);
    }
}
