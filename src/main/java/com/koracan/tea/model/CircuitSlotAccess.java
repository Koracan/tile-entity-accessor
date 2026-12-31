package com.koracan.tea.model;

public interface CircuitSlotAccess {

    int NO_CIRCUIT = 0;

    int MAX_CIRCUIT = 24;

    String ownerHandle();

    int index();

    String label();

    int circuit();

    default int maxCircuit() {
        return MAX_CIRCUIT;
    }

    void setCircuit(int circuit);
}
