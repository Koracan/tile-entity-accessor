package com.koracan.tea.mc;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

/**
 * Pure layout math for the 3x3x3 coke oven structure used by {@code /tea debug cokeoven}. Kept free of Minecraft/GT
 * classes so it can be unit tested without bootstrapping the game.
 *
 * <p>
 * The controller sits at the front center of the middle layer. The structure extends two blocks behind the controller
 * (opposite its front facing), one block up/down and one block left/right. Of the 27 positions one is the controller,
 * one is the air interior cell and 25 are brick cells; one brick cell (the back center) is replaced by the coke oven
 * hatch.
 */
public final class CokeOvenStructure {

    /** Horizontal direction the controller's front face points to. */
    public enum Facing {

        NORTH(0, -1),
        SOUTH(0, 1),
        EAST(1, 0),
        WEST(-1, 0);

        public final int dx;
        public final int dz;

        Facing(int dx, int dz) {
            this.dx = dx;
            this.dz = dz;
        }

        /** Parses north/south/east/west (case-insensitive, also accepts the first letter). */
        public static Facing parse(String text) {
            if (text == null) throw new IllegalArgumentException("Facing must not be null");
            String s = text.trim()
                .toLowerCase(Locale.ROOT);
            if ("north".equals(s) || "n".equals(s)) return NORTH;
            if ("south".equals(s) || "s".equals(s)) return SOUTH;
            if ("east".equals(s) || "e".equals(s)) return EAST;
            if ("west".equals(s) || "w".equals(s)) return WEST;
            throw new IllegalArgumentException("Unknown facing '" + text + "' (expected north, south, east or west)");
        }
    }

    /** A dimension-less block coordinate. */
    public static final class Coord {

        public final int x;
        public final int y;
        public final int z;

        public Coord(int x, int y, int z) {
            this.x = x;
            this.y = y;
            this.z = z;
        }

        @Override
        public boolean equals(Object o) {
            if (this == o) return true;
            if (!(o instanceof Coord)) return false;
            Coord c = (Coord) o;
            return x == c.x && y == c.y && z == c.z;
        }

        @Override
        public int hashCode() {
            int h = x;
            h = 31 * h + y;
            h = 31 * h + z;
            return h;
        }

        @Override
        public String toString() {
            return x + "," + y + "," + z;
        }
    }

    /** Computed structure positions. */
    public static final class Layout {

        public final Facing facing;
        public final Coord controller;
        public final Coord hatch;
        /** The center interior cell that must be air. */
        public final Coord air;
        /** Brick positions excluding the hatch position (24 entries). */
        public final List<Coord> bricks;

        Layout(Facing facing, Coord controller, Coord hatch, Coord air, List<Coord> bricks) {
            this.facing = facing;
            this.controller = controller;
            this.hatch = hatch;
            this.air = air;
            this.bricks = Collections.unmodifiableList(bricks);
        }
    }

    private CokeOvenStructure() {}

    /** Computes the structure layout for a controller at (cx, cy, cz) facing the given direction. */
    public static Layout layout(int cx, int cy, int cz, Facing facing) {
        if (facing == null) throw new IllegalArgumentException("facing must not be null");
        // Back = opposite of front facing; right = perpendicular horizontal axis (shape is symmetric left/right).
        int bx = -facing.dx;
        int bz = -facing.dz;
        int rx = bz;
        int rz = -bx;

        Coord controller = new Coord(cx, cy, cz);
        Coord air = new Coord(cx + bx, cy, cz + bz);
        Coord hatch = new Coord(cx + bx * 2, cy, cz + bz * 2);
        List<Coord> bricks = new ArrayList<Coord>(24);
        for (int ly = -1; ly <= 1; ly++) {
            for (int lz = 0; lz <= 2; lz++) {
                for (int lx = -1; lx <= 1; lx++) {
                    if (lx == 0 && ly == 0 && lz == 0) continue; // controller
                    if (lx == 0 && ly == 0 && lz == 1) continue; // air interior
                    Coord p = new Coord(cx + bx * lz + rx * lx, cy + ly, cz + bz * lz + rz * lx);
                    if (p.equals(hatch)) continue; // hatch replaces this brick
                    bricks.add(p);
                }
            }
        }
        return new Layout(facing, controller, hatch, air, bricks);
    }
}
