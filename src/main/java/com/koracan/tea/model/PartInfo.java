package com.koracan.tea.model;

public final class PartInfo {

    public final String handle;
    public final String name;

    public final String kind;

    public PartInfo(String handle, String name, String kind) {
        this.handle = handle;
        this.name = name == null ? "" : name;
        this.kind = kind == null ? "" : kind;
    }
}
