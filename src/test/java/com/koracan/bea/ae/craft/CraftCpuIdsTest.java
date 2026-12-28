package com.koracan.bea.ae.craft;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class CraftCpuIdsTest {

    @Test
    public void cpuHandleIsDeterministicAndFormatted() {
        String first = CraftCpuIds.cpuHandle(0, 10, 64, 20, 11, 65, 21);
        String second = CraftCpuIds.cpuHandle(0, 10, 64, 20, 11, 65, 21);
        assertEquals(first, second);
        assertTrue(first.matches("k-[0-9a-f]{16}"));
    }

    @Test
    public void cpuHandleDependsOnDimensionAndBounds() {
        String base = CraftCpuIds.cpuHandle(0, 10, 64, 20, 11, 65, 21);
        assertNotEquals(base, CraftCpuIds.cpuHandle(1, 10, 64, 20, 11, 65, 21));
        assertNotEquals(base, CraftCpuIds.cpuHandle(0, 12, 64, 20, 11, 65, 21));
        assertNotEquals(base, CraftCpuIds.cpuHandle(0, 10, 64, 20, 11, 65, 22));
        assertFalse(base.isEmpty());
    }
}
