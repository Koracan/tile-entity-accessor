package com.koracan.tea.core;

public final class FluidSelector {

    public final String handle;
    public final Integer port;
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
