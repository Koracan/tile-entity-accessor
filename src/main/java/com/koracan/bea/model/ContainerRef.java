package com.koracan.bea.model;

/** Lightweight header of a loaded container or machine. */
public final class ContainerRef {

    public final String handle;
    public final String kind;
    public final String name;
    public final Pos pos;
    /** Machine state if known (may be null in listings for performance). */
    public final MachineState machine;

    public ContainerRef(String handle, String kind, String name, Pos pos, MachineState machine) {
        this.handle = handle;
        this.kind = kind;
        this.name = name == null ? "" : name;
        this.pos = pos;
        this.machine = machine;
    }

    public boolean isMachine() {
        return "machine".equals(kind) || "multiblock".equals(kind);
    }
}
