package com.koracan.tea.core;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import com.koracan.tea.model.CircuitSlotAccess;
import com.koracan.tea.model.ContainerAccess;
import com.koracan.tea.model.FluidPortAccess;
import com.koracan.tea.model.ItemStackData;
import com.koracan.tea.model.MachineState;
import com.koracan.tea.model.PartInfo;
import com.koracan.tea.model.Pos;
import com.koracan.tea.model.SlotAccess;

/** In-memory container/machine for unit tests. */
final class FakeContainer implements ContainerAccess {

    final String handle;
    String kind;
    String name;
    Pos pos;
    MachineState machine;
    List<String> recipeMapIds = Collections.emptyList();
    final List<PartInfo> parts = new ArrayList<PartInfo>();
    final List<SlotAccess> slots = new ArrayList<SlotAccess>();
    final List<CircuitSlotAccess> circuits = new ArrayList<CircuitSlotAccess>();
    final List<FluidPortAccess> fluidPorts = new ArrayList<FluidPortAccess>();
    /** When true, slots() returns fresh wrapper instances backed by the same FakeSlots. */
    boolean freshSlotWrappers;

    FakeContainer(String handle, String kind, String name, Pos pos) {
        this.handle = handle;
        this.kind = kind;
        this.name = name;
        this.pos = pos;
        this.parts.add(new PartInfo(handle, name, kind));
    }

    FakeContainer machine(MachineState state) {
        this.machine = state;
        return this;
    }

    FakeContainer recipeMaps(String... ids) {
        this.recipeMapIds = Arrays.asList(ids);
        return this;
    }

    FakeContainer partKind(String partKind) {
        this.parts.clear();
        this.parts.add(new PartInfo(handle, name, partKind));
        return this;
    }

    FakeContainer addPart(PartInfo part) {
        this.parts.add(part);
        return this;
    }

    FakeContainer addSlot(FakeSlot slot) {
        this.slots.add(slot);
        return this;
    }

    FakeSlot addSlot(String owner, int index, String role, ItemStackData stack) {
        FakeSlot slot = new FakeSlot(owner, index, role, stack);
        this.slots.add(slot);
        return slot;
    }

    FakeContainer addFluidPort(FluidPortAccess port) {
        this.fluidPorts.add(port);
        return this;
    }

    FakeContainer addCircuit(FakeCircuitSlot circuit) {
        this.circuits.add(circuit);
        return this;
    }

    FakeContainer freshSlotWrappers() {
        this.freshSlotWrappers = true;
        return this;
    }

    @Override
    public String handle() {
        return handle;
    }

    @Override
    public String kind() {
        return kind;
    }

    @Override
    public String name() {
        return name;
    }

    @Override
    public Pos pos() {
        return pos;
    }

    @Override
    public MachineState machine() {
        return machine;
    }

    @Override
    public List<PartInfo> parts() {
        return parts;
    }

    @Override
    public List<String> recipeMapIds() {
        return recipeMapIds;
    }

    @Override
    public List<SlotAccess> slots() {
        if (!freshSlotWrappers) return slots;
        List<SlotAccess> out = new ArrayList<SlotAccess>();
        for (final SlotAccess delegate : slots) {
            out.add(new SlotAccess() {

                @Override
                public String ownerHandle() {
                    return delegate.ownerHandle();
                }

                @Override
                public int index() {
                    return delegate.index();
                }

                @Override
                public String role() {
                    return delegate.role();
                }

                @Override
                public String label() {
                    return delegate.label();
                }

                @Override
                public int capacity() {
                    return delegate.capacity();
                }

                @Override
                public boolean canInsert() {
                    return delegate.canInsert();
                }

                @Override
                public boolean canExtract() {
                    return delegate.canExtract();
                }

                @Override
                public ItemStackData get() {
                    return delegate.get();
                }

                @Override
                public void set(ItemStackData stack) {
                    delegate.set(stack);
                }
            });
        }
        return out;
    }

    @Override
    public List<CircuitSlotAccess> circuits() {
        return circuits;
    }

    @Override
    public List<FluidPortAccess> fluidPorts() {
        return fluidPorts;
    }
}
