package com.koracan.tea.core;

import com.koracan.tea.model.CircuitSlotAccess;

/** In-memory virtual circuit slot for unit tests. */
final class FakeCircuitSlot implements CircuitSlotAccess {

    final String owner;
    final int index;
    String label;
    int circuit;
    int maxCircuit = CircuitSlotAccess.MAX_CIRCUIT;
    int setCalls;
    RuntimeException failOnSet;

    FakeCircuitSlot(String owner, int index, String label, int circuit) {
        this.owner = owner;
        this.index = index;
        this.label = label;
        this.circuit = circuit;
    }

    FakeCircuitSlot maxCircuit(int max) {
        this.maxCircuit = max;
        return this;
    }

    FakeCircuitSlot failOnSet(RuntimeException failure) {
        this.failOnSet = failure;
        return this;
    }

    @Override
    public String ownerHandle() {
        return owner;
    }

    @Override
    public int index() {
        return index;
    }

    @Override
    public String label() {
        return label;
    }

    @Override
    public int circuit() {
        return circuit;
    }

    @Override
    public int maxCircuit() {
        return maxCircuit;
    }

    @Override
    public void setCircuit(int circuit) {
        setCalls++;
        if (failOnSet != null) throw failOnSet;
        if (circuit < NO_CIRCUIT || circuit > maxCircuit) {
            throw new IllegalArgumentException("invalid circuit " + circuit);
        }
        this.circuit = circuit;
    }
}
