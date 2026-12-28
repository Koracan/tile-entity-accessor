package com.koracan.bea.ae;

import java.util.UUID;

/** Derives stable AE network and node handles. */
public final class AeHandles {

    private AeHandles() {}

    /**
     * Returns a stable handle of the form {@code n-<16 lowercase hex>} for a grid UUID. The bits are mixed with a
     * 64-bit finalizer so handles stay deterministic across server restarts.
     */
    public static String networkHandle(UUID id) {
        if (id == null) throw new IllegalArgumentException("id must not be null");
        long h = id.getMostSignificantBits() ^ Long.rotateLeft(id.getLeastSignificantBits(), 32);
        return "n-" + hex16(mix64(h));
    }

    /**
     * Returns a stable handle of the form {@code p-<16 lowercase hex>} for a node at {@code (dim,x,y,z,side)}.
     * {@code side} is the ForgeDirection ordinal for cable-bus parts, or -1 for a block tile.
     */
    public static String nodeHandle(int dim, int x, int y, int z, int side) {
        long h = 0x9e3779b97f4a7c15L;
        h = mix64(h ^ (long) dim);
        h = mix64(h ^ (long) x);
        h = mix64(h ^ (long) y);
        h = mix64(h ^ (long) z);
        h = mix64(h ^ (long) side);
        return "p-" + hex16(h);
    }

    private static String hex16(long value) {
        String hex = Long.toHexString(value);
        StringBuilder sb = new StringBuilder(16);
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
