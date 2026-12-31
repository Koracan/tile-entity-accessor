package com.koracan.tea.core;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import com.koracan.tea.model.FluidStackData;
import com.koracan.tea.model.ItemStackData;
import com.koracan.tea.model.MachineState;
import com.koracan.tea.model.Pos;

public final class InspectView {

    public static final class PartView {

        public final String handle;
        public final String name;
        public final String kind;

        public PartView(String handle, String name, String kind) {
            this.handle = handle;
            this.name = name;
            this.kind = kind;
        }
    }

    public static final class SlotView {

        public final String owner;
        public final int index;
        public final String role;
        public final String label;
        public final int capacity;
        public final boolean canInsert;
        public final boolean canExtract;
        public final ItemStackData item;

        public SlotView(String owner, int index, String role, String label, int capacity, boolean canInsert,
            boolean canExtract, ItemStackData item) {
            this.owner = owner;
            this.index = index;
            this.role = role;
            this.label = label;
            this.capacity = capacity;
            this.canInsert = canInsert;
            this.canExtract = canExtract;
            this.item = item;
        }
    }

    public static final class FluidPortView {

        public final String owner;
        public final int index;
        public final String role;
        public final String label;
        public final int capacity;
        public final boolean canInsert;
        public final boolean canExtract;
        public final FluidStackData fluid;

        public FluidPortView(String owner, int index, String role, String label, int capacity, boolean canInsert,
            boolean canExtract, FluidStackData fluid) {
            this.owner = owner;
            this.index = index;
            this.role = role;
            this.label = label;
            this.capacity = capacity;
            this.canInsert = canInsert;
            this.canExtract = canExtract;
            this.fluid = fluid;
        }
    }

    public final String handle;
    public final String kind;
    public final String name;
    public final Pos pos;
    public final MachineState machine;
    public final boolean includeNbt;
    public final List<PartView> parts;
    public final List<SlotView> slots;
    public final List<CircuitSlotView> circuits;
    public final List<FluidPortView> fluidPorts;

    public InspectView(String handle, String kind, String name, Pos pos, MachineState machine, boolean includeNbt,
        List<PartView> parts, List<SlotView> slots, List<CircuitSlotView> circuits, List<FluidPortView> fluidPorts) {
        this.handle = handle;
        this.kind = kind;
        this.name = name;
        this.pos = pos;
        this.machine = machine;
        this.includeNbt = includeNbt;
        this.parts = Collections.unmodifiableList(new ArrayList<PartView>(parts));
        this.slots = Collections.unmodifiableList(new ArrayList<SlotView>(slots));
        this.circuits = Collections.unmodifiableList(new ArrayList<CircuitSlotView>(circuits));
        this.fluidPorts = Collections.unmodifiableList(new ArrayList<FluidPortView>(fluidPorts));
    }
}
