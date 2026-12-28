package com.koracan.bea.model;

/** A physical container/part that contributes slots to a logical container or machine. */
public final class PartInfo {

    public final String handle;
    public final String name;
    /** "controller", "hatch", "bus", "container", ... */
    public final String kind;

    public PartInfo(String handle, String name, String kind) {
        this.handle = handle;
        this.name = name == null ? "" : name;
        this.kind = kind == null ? "" : kind;
    }
}
