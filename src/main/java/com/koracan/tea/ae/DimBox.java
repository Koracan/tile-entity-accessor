package com.koracan.tea.ae;

import com.koracan.tea.model.Pos;

public final class DimBox {

    public final int dim;
    public final int[] min;
    public final int[] max;

    public DimBox(int dim, int[] min, int[] max) {
        this.dim = dim;
        this.min = min == null ? new int[3] : min.clone();
        this.max = max == null ? new int[3] : max.clone();
    }

    public boolean contains(Pos pos) {
        if (pos == null || pos.dim != dim) return false;
        return pos.x >= min[0] && pos.x <= max[0]
            && pos.y >= min[1]
            && pos.y <= max[1]
            && pos.z >= min[2]
            && pos.z <= max[2];
    }
}
