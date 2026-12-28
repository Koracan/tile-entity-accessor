package com.koracan.bea.ae;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertTrue;

import java.util.UUID;

import org.junit.Test;

public class AeHandlesTest {

    @Test
    public void zeroUuidProducesZeroPaddedNetworkHandle() {
        assertEquals("n-0000000000000000", AeHandles.networkHandle(new UUID(0L, 0L)));
    }

    @Test
    public void networkHandleFormatIsStable() {
        UUID uuid = UUID.fromString("123e4567-e89b-12d3-a456-426614174000");
        String handle = AeHandles.networkHandle(uuid);
        assertTrue(handle.matches("n-[0-9a-f]{16}"));
        assertEquals(handle, AeHandles.networkHandle(UUID.fromString("123e4567-e89b-12d3-a456-426614174000")));
    }

    @Test
    public void distinctUuidsProduceDistinctNetworkHandles() {
        UUID a = new UUID(1L, 2L);
        UUID b = new UUID(2L, 1L);
        UUID c = new UUID(1L, 3L);
        UUID d = new UUID(0x1234567890abcdefL, 0xfedcba0987654321L);
        assertNotEquals(AeHandles.networkHandle(a), AeHandles.networkHandle(b));
        assertNotEquals(AeHandles.networkHandle(a), AeHandles.networkHandle(c));
        assertNotEquals(AeHandles.networkHandle(b), AeHandles.networkHandle(c));
        assertNotEquals(AeHandles.networkHandle(a), AeHandles.networkHandle(d));
        for (int i = 0; i < 100; i++) {
            String h = AeHandles.networkHandle(UUID.randomUUID());
            assertTrue(h.matches("n-[0-9a-f]{16}"));
        }
    }

    @Test(expected = IllegalArgumentException.class)
    public void nullUuidIsRejected() {
        AeHandles.networkHandle(null);
    }

    @Test
    public void nodeHandleFormatIsStableAndDistinguishesPositionAndSide() {
        String handle = AeHandles.nodeHandle(0, 10, 64, -20, -1);
        assertTrue(handle.matches("p-[0-9a-f]{16}"));
        assertEquals(handle, AeHandles.nodeHandle(0, 10, 64, -20, -1));
        assertNotEquals(handle, AeHandles.nodeHandle(1, 10, 64, -20, -1));
        assertNotEquals(handle, AeHandles.nodeHandle(0, 11, 64, -20, -1));
        assertNotEquals(handle, AeHandles.nodeHandle(0, 10, 65, -20, -1));
        assertNotEquals(handle, AeHandles.nodeHandle(0, 10, 64, -19, -1));
        assertNotEquals(handle, AeHandles.nodeHandle(0, 10, 64, -20, 1));
        assertNotEquals(AeHandles.nodeHandle(0, 10, 64, -20, -1), AeHandles.nodeHandle(0, 10, 64, -20, 6));
        for (int side = -1; side <= 6; side++) {
            assertTrue(
                AeHandles.nodeHandle(0, 1, 2, 3, side)
                    .matches("p-[0-9a-f]{16}"));
        }
    }
}
