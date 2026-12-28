package com.koracan.bea.ae;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertTrue;

import java.util.UUID;

import org.junit.Test;

public class AeHandleTest {

    @Test
    public void zeroUuidProducesZeroPaddedHandle() {
        assertEquals("n-0000000000000000", AeHandle.fromUuid(new UUID(0L, 0L)));
    }

    @Test
    public void handleFormatIsStable() {
        UUID uuid = UUID.fromString("123e4567-e89b-12d3-a456-426614174000");
        String handle = AeHandle.fromUuid(uuid);
        assertTrue(handle.matches("n-[0-9a-f]{16}"));
        assertEquals(handle, AeHandle.fromUuid(UUID.fromString("123e4567-e89b-12d3-a456-426614174000")));
    }

    @Test
    public void distinctUuidsProduceDistinctHandles() {
        UUID a = new UUID(1L, 2L);
        UUID b = new UUID(2L, 1L);
        UUID c = new UUID(1L, 3L);
        UUID d = new UUID(0x1234567890abcdefL, 0xfedcba0987654321L);
        assertNotEquals(AeHandle.fromUuid(a), AeHandle.fromUuid(b));
        assertNotEquals(AeHandle.fromUuid(a), AeHandle.fromUuid(c));
        assertNotEquals(AeHandle.fromUuid(b), AeHandle.fromUuid(c));
        assertNotEquals(AeHandle.fromUuid(a), AeHandle.fromUuid(d));
        for (int i = 0; i < 100; i++) {
            String h = AeHandle.fromUuid(UUID.randomUUID());
            assertTrue(h.matches("n-[0-9a-f]{16}"));
        }
    }

    @Test(expected = IllegalArgumentException.class)
    public void nullUuidIsRejected() {
        AeHandle.fromUuid(null);
    }
}
