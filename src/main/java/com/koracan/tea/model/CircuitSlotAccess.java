package com.koracan.tea.model;

/**
 * Live access to a machine or part virtual configuration circuit slot (GT integrated circuit selector). Only valid on
 * the server tick thread.
 */
public interface CircuitSlotAccess {

    /** Circuit value meaning "no circuit configured". */
    int NO_CIRCUIT = 0;
    /** Highest supported programmed circuit number (GT ItemIntegratedCircuit.MAX_CIRCUIT_NUMBER). */
    int MAX_CIRCUIT = 24;

    /** Handle of the physical container / part that owns this circuit slot. */
    String ownerHandle();

    /** Slot index inside the owning machine/part inventory. */
    int index();

    /** Short human readable label, e.g. "input bus 0 circuit". */
    String label();

    /** Current circuit number, or {@link #NO_CIRCUIT} when unconfigured. */
    int circuit();

    /** Maximum circuit number accepted by this slot. */
    default int maxCircuit() {
        return MAX_CIRCUIT;
    }

    /** Sets the configured circuit; {@link #NO_CIRCUIT} clears the slot. */
    void setCircuit(int circuit);
}
