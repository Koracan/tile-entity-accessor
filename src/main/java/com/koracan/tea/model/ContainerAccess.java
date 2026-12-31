package com.koracan.tea.model;

import java.util.ArrayList;
import java.util.List;

public interface ContainerAccess {

    String handle();

    String kind();

    String name();

    Pos pos();

    MachineState machine();

    List<PartInfo> parts();

    default List<String> recipeMapIds() {
        return java.util.Collections.emptyList();
    }

    List<SlotAccess> slots();

    default List<CircuitSlotAccess> circuits() {
        return java.util.Collections.emptyList();
    }

    default List<FluidPortAccess> fluidPorts() {
        return java.util.Collections.emptyList();
    }

    default List<SlotAccess> slotsByRole(String role) {
        List<SlotAccess> out = new ArrayList<SlotAccess>();
        for (SlotAccess s : slots()) {
            if (role == null || Roles.ALL.equals(role) || role.equals(s.role())) out.add(s);
        }
        return out;
    }

    default List<FluidPortAccess> fluidPortsByRole(String role) {
        List<FluidPortAccess> out = new ArrayList<FluidPortAccess>();
        List<FluidPortAccess> ports = fluidPorts();
        if (ports == null) return out;
        for (FluidPortAccess port : ports) {
            if (port == null) continue;
            if (role == null || Roles.ALL.equals(role) || role.equals(port.role())) out.add(port);
        }
        return out;
    }
}
