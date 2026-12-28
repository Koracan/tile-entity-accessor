package com.koracan.bea.mc;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertTrue;

import java.util.HashSet;
import java.util.Set;

import org.junit.Test;

public class CokeOvenStructureTest {

    @Test
    public void northFacingLayoutHasExpectedCoordinates() {
        CokeOvenStructure.Layout layout = CokeOvenStructure.layout(10, 64, 20, CokeOvenStructure.Facing.NORTH);
        assertEquals(new CokeOvenStructure.Coord(10, 64, 20), layout.controller);
        // Facing north => structure extends south (+z) behind the controller.
        assertEquals(new CokeOvenStructure.Coord(10, 64, 21), layout.air);
        assertEquals(new CokeOvenStructure.Coord(10, 64, 22), layout.hatch);
        assertEquals(24, layout.bricks.size());
        assertTrue(layout.bricks.contains(new CokeOvenStructure.Coord(10, 65, 20)));
        assertTrue(layout.bricks.contains(new CokeOvenStructure.Coord(9, 63, 22)));
        assertTrue(layout.bricks.contains(new CokeOvenStructure.Coord(11, 64, 22)));
        assertFalse(layout.bricks.contains(layout.controller));
        assertFalse(layout.bricks.contains(layout.air));
        assertFalse(layout.bricks.contains(layout.hatch));
    }

    @Test
    public void allFacingsProduceValidDisjoint3x3x3Layouts() {
        int cx = 7;
        int cy = 64;
        int cz = -3;
        int[][] directions = { { 0, -1 }, { 0, 1 }, { 1, 0 }, { -1, 0 } };
        CokeOvenStructure.Facing[] facings = { CokeOvenStructure.Facing.NORTH, CokeOvenStructure.Facing.SOUTH,
            CokeOvenStructure.Facing.EAST, CokeOvenStructure.Facing.WEST };
        for (int f = 0; f < facings.length; f++) {
            CokeOvenStructure.Layout layout = CokeOvenStructure.layout(cx, cy, cz, facings[f]);
            int fx = directions[f][0];
            int fz = directions[f][1];
            assertEquals(new CokeOvenStructure.Coord(cx, cy, cz), layout.controller);
            assertEquals(new CokeOvenStructure.Coord(cx - fx, cy, cz - fz), layout.air);
            assertEquals(new CokeOvenStructure.Coord(cx - fx * 2, cy, cz - fz * 2), layout.hatch);
            assertEquals(24, layout.bricks.size());

            Set<CokeOvenStructure.Coord> all = new HashSet<CokeOvenStructure.Coord>(layout.bricks);
            all.add(layout.controller);
            all.add(layout.air);
            all.add(layout.hatch);
            assertEquals(27, all.size());
            for (CokeOvenStructure.Coord p : all) {
                int dx = p.x - cx;
                int dy = p.y - cy;
                int dz = p.z - cz;
                assertTrue(Math.abs(dx) <= 2 && Math.abs(dy) <= 1 && Math.abs(dz) <= 2);
                assertTrue(Math.abs(dy) <= 1);
                // All cells lie on the 3x3x3 shell around controller with depth along -facing.
                int depth = dx * fx + dz * fz; // negative when behind
                assertTrue(depth <= 0 && depth >= -2);
            }
        }
    }

    @Test
    public void layoutsDifferBetweenFacings() {
        CokeOvenStructure.Layout north = CokeOvenStructure.layout(0, 64, 0, CokeOvenStructure.Facing.NORTH);
        CokeOvenStructure.Layout east = CokeOvenStructure.layout(0, 64, 0, CokeOvenStructure.Facing.EAST);
        assertNotEquals(north.hatch, east.hatch);
        assertEquals(new CokeOvenStructure.Coord(-2, 64, 0), east.hatch);
        assertEquals(new CokeOvenStructure.Coord(-1, 64, 0), east.air);
    }

    @Test
    public void facingParsingAcceptsNamesAndAbbreviations() {
        assertEquals(CokeOvenStructure.Facing.NORTH, CokeOvenStructure.Facing.parse("north"));
        assertEquals(CokeOvenStructure.Facing.NORTH, CokeOvenStructure.Facing.parse(" NORTH "));
        assertEquals(CokeOvenStructure.Facing.NORTH, CokeOvenStructure.Facing.parse("n"));
        assertEquals(CokeOvenStructure.Facing.SOUTH, CokeOvenStructure.Facing.parse("south"));
        assertEquals(CokeOvenStructure.Facing.EAST, CokeOvenStructure.Facing.parse("East"));
        assertEquals(CokeOvenStructure.Facing.WEST, CokeOvenStructure.Facing.parse("w"));
        try {
            CokeOvenStructure.Facing.parse("up");
            org.junit.Assert.fail("expected IllegalArgumentException");
        } catch (IllegalArgumentException expected) {
            assertTrue(
                expected.getMessage()
                    .contains("up"));
        }
    }
}
