package com.koracan.tea.ae.craft;

public enum CraftJobState {

    RUNNING("running"),
    DONE("done"),
    CANCELLED("cancelled"),
    FAILED("failed");

    public final String wire;

    CraftJobState(String wire) {
        this.wire = wire;
    }

    public boolean isTerminal() {
        return this != RUNNING;
    }
}
