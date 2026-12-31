package com.koracan.tea.core;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

public final class MachineCircuitResult {

    public final String handle;
    public final List<CircuitSlotView> circuits;

    public MachineCircuitResult(String handle, List<CircuitSlotView> circuits) {
        this.handle = handle;
        this.circuits = Collections.unmodifiableList(new ArrayList<CircuitSlotView>(circuits));
    }
}
