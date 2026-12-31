package com.koracan.tea.core;

public final class CircuitGetRequest {

    public final String handle;
    public final String owner;

    public CircuitGetRequest(String handle, String owner) {
        this.handle = handle;
        this.owner = owner;
    }
}
