package com.koracan.tea.mc;

import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import com.koracan.tea.model.Pos;

public final class McHandleRegistry {

    private static final Logger LOG = LogManager.getLogger("tea");

    public static final String CONTAINER_PREFIX = "c-";
    public static final String MACHINE_PREFIX = "m-";

    private static final long FNV_OFFSET = 0xcbf29ce484222325L;
    private static final long FNV_PRIME = 0x100000001b3L;

    public static final class Registration {

        public final String handle;
        public final Pos pos;
        public final String kind;
        public final boolean machine;

        Registration(String handle, Pos pos, String kind, boolean machine) {
            this.handle = handle;
            this.pos = pos;
            this.kind = kind;
            this.machine = machine;
        }
    }

    private final Map<String, Registration> byHandle = new HashMap<String, Registration>();

    public static long handleHash(int dim, int x, int y, int z) {
        long h = FNV_OFFSET;
        h = hashStep(h, dim);
        h = hashStep(h, x);
        h = hashStep(h, y);
        h = hashStep(h, z);
        return mix64(h);
    }

    private static long hashStep(long h, int value) {
        long v = value & 0xFFFFFFFFL;
        h ^= v;
        h *= FNV_PRIME;
        h ^= h >>> 32;
        return h;
    }

    private static long mix64(long z) {
        z = (z ^ (z >>> 30)) * 0xbf58476d1ce4e5b9L;
        z = (z ^ (z >>> 27)) * 0x94d049bb133111ebL;
        return z ^ (z >>> 31);
    }

    public static String containerHandle(Pos pos) {
        return containerHandle(pos.dim, pos.x, pos.y, pos.z);
    }

    public static String containerHandle(int dim, int x, int y, int z) {
        return CONTAINER_PREFIX + hex(handleHash(dim, x, y, z));
    }

    public static String machineHandle(Pos pos) {
        return machineHandle(pos.dim, pos.x, pos.y, pos.z);
    }

    public static String machineHandle(int dim, int x, int y, int z) {
        return MACHINE_PREFIX + hex(handleHash(dim, x, y, z));
    }

    private static String hex(long value) {
        return String.format(Locale.ROOT, "%016x", value);
    }

    public void clear() {
        byHandle.clear();
    }

    public int size() {
        return byHandle.size();
    }

    public String registerContainer(Pos pos, String kind) {
        return register(containerHandle(pos), pos, kind, false);
    }

    public String registerMachine(Pos pos, String kind) {
        return register(machineHandle(pos), pos, kind, true);
    }

    public String registerPart(Pos pos, String partKind) {
        return register(containerHandle(pos), pos, partKind == null ? "part" : partKind, false);
    }

    private String register(String handle, Pos pos, String kind, boolean machine) {
        Registration existing = byHandle.get(handle);
        if (existing != null && !existing.pos.equals(pos)) {
            // 64 bit hash collision between two loaded positions: keep the first one and report it.
            LOG.warn(
                "Handle collision for {}: keeping {} ({}), ignoring {} ({})",
                handle,
                existing.pos,
                existing.kind,
                pos,
                kind);
            return handle;
        }
        byHandle.put(handle, new Registration(handle, pos, kind == null ? "" : kind, machine));
        return handle;
    }

    public Registration resolve(String handle) {
        if (handle == null) return null;
        return byHandle.get(handle);
    }

    public boolean isKnown(String handle) {
        return resolve(handle) != null;
    }
}
