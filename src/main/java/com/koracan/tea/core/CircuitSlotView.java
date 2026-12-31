package com.koracan.tea.core;

import com.koracan.tea.model.CircuitSlotAccess;

public final class CircuitSlotView {

    public final String owner;
    public final int index;
    public final String label;
    public final int circuit;
    public final int maxCircuit;

    public CircuitSlotView(String owner, int index, String label, int circuit, int maxCircuit) {
        this.owner = owner;
        this.index = index;
        this.label = label;
        this.circuit = circuit;
        this.maxCircuit = maxCircuit;
    }

    public static CircuitSlotView of(CircuitSlotAccess circuit) {
        return new CircuitSlotView(
            circuit.ownerHandle(),
            circuit.index(),
            circuit.label(),
            circuit.circuit(),
            circuit.maxCircuit());
    }
}
