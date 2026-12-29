package com.koracan.tea.mc;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import com.koracan.tea.model.Pos;

public class McHandleRegistryTest {

    @Test
    public void handlesAreDeterministicAndMatchStableVectors() {
        assertEquals("c-36d69aa1ff3cbd96", McHandleRegistry.containerHandle(0, 0, 64, 0));
        assertEquals("m-36d69aa1ff3cbd96", McHandleRegistry.machineHandle(0, 0, 64, 0));
        assertEquals("c-2fdd31f6e2d1f750", McHandleRegistry.containerHandle(0, 10, 64, -20));
        assertEquals("m-158025f5df6f1659", McHandleRegistry.machineHandle(-1, 0, 0, 0));
        assertEquals("c-092faa0025408828", McHandleRegistry.containerHandle(new Pos(0, -5, 70, 100)));
        // Repeated calls are identical.
        for (int i = 0; i < 5; i++) {
            assertEquals(McHandleRegistry.containerHandle(0, 0, 64, 0), McHandleRegistry.containerHandle(0, 0, 64, 0));
            assertEquals(McHandleRegistry.machineHandle(0, 0, 64, 0), McHandleRegistry.machineHandle(0, 0, 64, 0));
        }
    }

    @Test
    public void handlesHaveExpectedFormatAndNoTrivialCollisions() {
        String[] handles = new String[8];
        handles[0] = McHandleRegistry.containerHandle(0, 0, 0, 0);
        handles[1] = McHandleRegistry.containerHandle(1, 0, 0, 0);
        handles[2] = McHandleRegistry.containerHandle(0, 1, 0, 0);
        handles[3] = McHandleRegistry.containerHandle(0, 0, 1, 0);
        handles[4] = McHandleRegistry.containerHandle(0, 0, 0, 1);
        handles[5] = McHandleRegistry.containerHandle(0, -1, 0, 0);
        handles[6] = McHandleRegistry.containerHandle(0, 0, -1, 0);
        handles[7] = McHandleRegistry.containerHandle(0, 0, 0, -1);
        for (int i = 0; i < handles.length; i++) {
            assertTrue(handles[i].matches("c-[0-9a-f]{16}"));
            for (int j = i + 1; j < handles.length; j++) {
                assertNotEquals(handles[i], handles[j]);
            }
        }
        assertNotEquals(McHandleRegistry.containerHandle(0, 3, 4, 5), McHandleRegistry.machineHandle(0, 3, 4, 5));
    }

    @Test
    public void registryResolvesRegisteredHandlesAndCanBeCleared() {
        McHandleRegistry reg = new McHandleRegistry();
        Pos containerPos = new Pos(0, 10, 64, 20);
        Pos machinePos = new Pos(-1, 5, 70, -3);
        Pos partPos = new Pos(0, 11, 64, 20);

        String ch = reg.registerContainer(containerPos, "chest");
        String mh = reg.registerMachine(machinePos, "multiblock");
        String ph = reg.registerPart(partPos, "hatch");

        assertEquals(McHandleRegistry.containerHandle(containerPos), ch);
        assertEquals(McHandleRegistry.machineHandle(machinePos), mh);
        assertEquals(McHandleRegistry.containerHandle(partPos), ph);
        assertEquals(3, reg.size());

        McHandleRegistry.Registration cr = reg.resolve(ch);
        assertNotNull(cr);
        assertEquals(containerPos, cr.pos);
        assertEquals("chest", cr.kind);
        assertFalse(cr.machine);

        McHandleRegistry.Registration mr = reg.resolve(mh);
        assertNotNull(mr);
        assertEquals(machinePos, mr.pos);
        assertEquals("multiblock", mr.kind);
        assertEquals(machinePos.dim, mr.pos.dim);
        assertTrue(mr.machine);

        McHandleRegistry.Registration pr = reg.resolve(ph);
        assertNotNull(pr);
        assertEquals("hatch", pr.kind);
        assertFalse(pr.machine);

        assertTrue(reg.isKnown(mh));
        assertNull(reg.resolve("c-0000000000000000"));
        assertFalse(reg.isKnown(null));

        reg.clear();
        assertEquals(0, reg.size());
        assertNull(reg.resolve(ch));
    }
}
