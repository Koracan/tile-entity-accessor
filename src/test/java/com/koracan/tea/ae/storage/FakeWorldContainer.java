package com.koracan.tea.ae.storage;

import java.util.ArrayList;
import java.util.List;

import com.koracan.tea.model.ContainerAccess;
import com.koracan.tea.model.FluidPortAccess;
import com.koracan.tea.model.MachineState;
import com.koracan.tea.model.PartInfo;
import com.koracan.tea.model.Pos;
import com.koracan.tea.model.SlotAccess;

/** In-memory container/machine for storage move tests. */
final class FakeWorldContainer implements ContainerAccess {

    final String handle;
    String kind;
    String name;
    final Pos pos;
    final List<SlotAccess> slots = new ArrayList<SlotAccess>();
    final List<FluidPortAccess> fluidPorts = new ArrayList<FluidPortAccess>();

    FakeWorldContainer(String handle, String kind, String name) {
        this(handle, kind, name, new Pos(0, 0, 0, 0));
    }

    FakeWorldContainer(String handle, String kind, String name, Pos pos) {
        this.handle = handle;
        this.kind = kind;
        this.name = name;
        this.pos = pos;
    }

    FakeWorldSlot addSlot(int index, String role, int capacity, com.koracan.tea.model.ItemStackData stack) {
        FakeWorldSlot slot = new FakeWorldSlot(handle, index, role, capacity, stack);
        slots.add(slot);
        return slot;
    }

    FakeWorldSlot addSlot(FakeWorldSlot slot) {
        slots.add(slot);
        return slot;
    }

    FakeWorldFluidPort addFluidPort(int index, String role, int capacity, com.koracan.tea.model.FluidStackData stack) {
        FakeWorldFluidPort port = new FakeWorldFluidPort(handle, index, role, "port " + index, capacity, stack);
        fluidPorts.add(port);
        return port;
    }

    FakeWorldFluidPort addFluidPort(FakeWorldFluidPort port) {
        fluidPorts.add(port);
        return port;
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
        return null;
    }

    @Override
    public List<PartInfo> parts() {
        List<PartInfo> parts = new ArrayList<PartInfo>();
        parts.add(new PartInfo(handle, name, kind));
        return parts;
    }

    @Override
    public List<SlotAccess> slots() {
        return slots;
    }

    @Override
    public List<FluidPortAccess> fluidPorts() {
        return fluidPorts;
    }
}
