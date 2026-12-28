package com.koracan.bea.ae;

import java.util.UUID;

/** Derives stable AE network handles from grid UUIDs. */
public final class AeHandle {

    private AeHandle() {}

    /**
     * Returns a stable handle of the form {@code n-<16 lowercase hex>} for a grid UUID. The UUID bits are mixed with
     * a 64-bit finalizer so handles are well distributed while remaining deterministic across server restarts.
     */
    public static String fromUuid(UUID uuid) {
        if (uuid == null) throw new IllegalArgumentException("uuid must not be null");
        long h = uuid.getMostSignificantBits() ^ Long.rotateLeft(uuid.getLeastSignificantBits(), 32);
        h = mix64(h);
        String hex = Long.toHexString(h);
        StringBuilder sb = new StringBuilder(18);
        sb.append("n-");
        for (int i = hex.length(); i < 16; i++) {
            sb.append('0');
        }
        sb.append(hex);
        return sb.toString();
    }

    private static long mix64(long z) {
        z = (z ^ (z >>> 33)) * 0xff51afd7ed558ccdL;
        z = (z ^ (z >>> 33)) * 0xc4ceb9fe1a85ec53L;
        return z ^ (z >>> 33);
    }
}
