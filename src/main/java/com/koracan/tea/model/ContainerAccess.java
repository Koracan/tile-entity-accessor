package com.koracan.tea.model;

import java.util.ArrayList;
import java.util.List;

/**
 * Live view of a logical container or machine on the server tick thread. A logical machine aggregates its controller
 * and all hatches/buses into one handle.
 */
public interface ContainerAccess {

    String handle();

    /** "chest", "container", "machine", "multiblock", ... */
    String kind();

    /** Display name, e.g. "Chest", "Coke Oven". */
    String name();

    Pos pos();

    /** Machine state, or null for plain containers. */
    MachineState machine();

    /** Physical parts contributing slots; always at least one entry. */
    List<PartInfo> parts();

    /** Recipe map ids this machine can run (empty for non-machines). */
    default List<String> recipeMapIds() {
        return java.util.Collections.emptyList();
    }

    /** All slots across all parts. */
    List<SlotAccess> slots();

    /**
     * Configurable virtual programming circuit slots across all parts (empty for containers / unsupported machines).
     */
    default List<CircuitSlotAccess> circuits() {
        return java.util.Collections.emptyList();
    }

    /** All fluid ports across all parts (empty for item-only containers). */
    default List<FluidPortAccess> fluidPorts() {
        return java.util.Collections.emptyList();
    }

    /**
     * Slots matching a role. Use {@link Roles#ALL} for every slot. For machines {@link Roles#INPUT} and
     * {@link Roles#OUTPUT} select the logical input/output side.
     */
    default List<SlotAccess> slotsByRole(String role) {
        List<SlotAccess> out = new ArrayList<SlotAccess>();
        for (SlotAccess s : slots()) {
            if (role == null || Roles.ALL.equals(role) || role.equals(s.role())) out.add(s);
        }
        return out;
    }

    /**
     * Fluid ports matching a role. Use {@link Roles#ALL} for every port. For machines {@link Roles#INPUT} and
     * {@link Roles#OUTPUT} select logical input/output fluid ports.
     */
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
