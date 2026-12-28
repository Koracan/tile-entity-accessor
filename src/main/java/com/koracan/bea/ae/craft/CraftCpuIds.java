package com.koracan.bea.ae.craft;

/**
 * Deterministic crafting CPU handles {@code k-<16 lowercase hex>} derived from the CPU cluster's tile bounds
 * (dimension and min/max block coordinates). The hash is stable across server restarts.
 */
public final class CraftCpuIds {

    private CraftCpuIds() {}

    public static String cpuHandle(int dim, int minX, int minY, int minZ, int maxX, int maxY, int maxZ) {
        long h = 0x517cc1b727220a95L;
        h = mix64(h ^ (long) dim);
        h = mix64(h ^ (long) minX);
        h = mix64(h ^ (long) minY);
        h = mix64(h ^ (long) minZ);
        h = mix64(h ^ (long) maxX);
        h = mix64(h ^ (long) maxY);
        h = mix64(h ^ (long) maxZ);
        return "k-" + hex16(h);
    }

    static String hex16(long value) {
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
