package com.koracan.bea.model;

/** A block position inside a dimension. */
public final class Pos {

    public final int dim;
    public final int x;
    public final int y;
    public final int z;

    public Pos(int dim, int x, int y, int z) {
        this.dim = dim;
        this.x = x;
        this.y = y;
        this.z = z;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (!(o instanceof Pos)) return false;
        Pos p = (Pos) o;
        return dim == p.dim && x == p.x && y == p.y && z == p.z;
    }

    @Override
    public int hashCode() {
        int h = dim;
        h = 31 * h + x;
        h = 31 * h + y;
        h = 31 * h + z;
        return h;
    }

    @Override
    public String toString() {
        return "dim" + dim + ":" + x + "," + y + "," + z;
    }
}
