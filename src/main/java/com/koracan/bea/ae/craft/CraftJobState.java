package com.koracan.bea.ae.craft;

/** Lifecycle state of a crafting job tracked by the craft service. */
public enum CraftJobState {

    RUNNING("running"),
    DONE("done"),
    CANCELLED("cancelled"),
    FAILED("failed");

    /** Wire name used in job views and {@code ae.craft.state} events. */
    public final String wire;

    CraftJobState(String wire) {
        this.wire = wire;
    }

    public boolean isTerminal() {
        return this != RUNNING;
    }
}
