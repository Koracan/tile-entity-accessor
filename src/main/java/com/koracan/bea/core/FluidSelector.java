package com.koracan.bea.core;

/** Selects fluid ports inside one container/machine: an explicit logical port index or a role. */
public final class FluidSelector {

    public final String handle;
    /** Logical fluid port index from inspect.fluidPorts, or null when not specified. */
    public final Integer port;
    /** Role filter (input/output/storage/other/all), or null for the default. */
    public final String role;

    public FluidSelector(String handle, Integer port, String role) {
        this.handle = handle;
        this.port = port;
        this.role = role;
    }

    public static FluidSelector byPort(String handle, int port) {
        return new FluidSelector(handle, Integer.valueOf(port), null);
    }

    public static FluidSelector byRole(String handle, String role) {
        return new FluidSelector(handle, null, role);
    }

    public static FluidSelector all(String handle) {
        return new FluidSelector(handle, null, null);
    }
}
