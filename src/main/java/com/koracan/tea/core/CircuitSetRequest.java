package com.koracan.tea.core;

public final class CircuitSetRequest {

    public final String handle;
    public final String owner;
    public final int circuit;

    public CircuitSetRequest(String handle, String owner, int circuit) {
        this.handle = handle;
        this.owner = owner;
        this.circuit = circuit;
    }
}
