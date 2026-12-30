package com.koracan.tea.mc;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import net.minecraft.inventory.IInventory;

import com.jaquadro.minecraft.storagedrawers.api.storage.IDrawer;
import com.jaquadro.minecraft.storagedrawers.api.storage.IDrawerGroup;
import com.koracan.tea.model.CircuitSlotAccess;
import com.koracan.tea.model.ContainerAccess;
import com.koracan.tea.model.FluidPortAccess;
import com.koracan.tea.model.MachineState;
import com.koracan.tea.model.PartInfo;
import com.koracan.tea.model.Pos;
import com.koracan.tea.model.Roles;
import com.koracan.tea.model.SlotAccess;

/** Immutable snapshot holder for a live {@link ContainerAccess}. Slots themselves are live views. */
public final class McContainerAccess implements ContainerAccess {

    private final String handle;
    private final String kind;
    private final String name;
    private final Pos pos;
    private final MachineState machine;
    private final List<PartInfo> parts;
    private final List<SlotAccess> slots;
    private final List<CircuitSlotAccess> circuits;
    private final List<FluidPortAccess> fluidPorts;
    private final List<String> recipeMapIds;

    public McContainerAccess(String handle, String kind, String name, Pos pos, MachineState machine,
        List<PartInfo> parts, List<SlotAccess> slots, List<String> recipeMapIds) {
        this(handle, kind, name, pos, machine, parts, slots, recipeMapIds, null);
    }

    public McContainerAccess(String handle, String kind, String name, Pos pos, MachineState machine,
        List<PartInfo> parts, List<SlotAccess> slots, List<String> recipeMapIds, List<FluidPortAccess> fluidPorts) {
        this(handle, kind, name, pos, machine, parts, slots, recipeMapIds, fluidPorts, null);
    }

    public McContainerAccess(String handle, String kind, String name, Pos pos, MachineState machine,
        List<PartInfo> parts, List<SlotAccess> slots, List<String> recipeMapIds, List<FluidPortAccess> fluidPorts,
        List<CircuitSlotAccess> circuits) {
        this.handle = handle == null ? "" : handle;
        this.kind = kind == null ? "" : kind;
        this.name = name == null ? "" : name;
        this.pos = pos;
        this.machine = machine;
        List<PartInfo> safeParts = new ArrayList<PartInfo>();
        if (parts != null) safeParts.addAll(parts);
        if (safeParts.isEmpty()) {
            safeParts.add(new PartInfo(this.handle, this.name, "container"));
        }
        this.parts = Collections.unmodifiableList(safeParts);
        this.slots = Collections
            .unmodifiableList(new ArrayList<SlotAccess>(slots == null ? Collections.<SlotAccess>emptyList() : slots));
        this.circuits = Collections.unmodifiableList(
            new ArrayList<CircuitSlotAccess>(circuits == null ? Collections.<CircuitSlotAccess>emptyList() : circuits));
        this.fluidPorts = Collections.unmodifiableList(
            new ArrayList<FluidPortAccess>(fluidPorts == null ? Collections.<FluidPortAccess>emptyList() : fluidPorts));
        this.recipeMapIds = Collections.unmodifiableList(
            new ArrayList<String>(recipeMapIds == null ? Collections.<String>emptyList() : recipeMapIds));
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
        return slots;
    }

    @Override
    public List<CircuitSlotAccess> circuits() {
        return circuits;
    }

    @Override
    public List<FluidPortAccess> fluidPorts() {
        return fluidPorts;
    }

    /** Builds a generic plain container view (chest/container) over a live inventory. */
    public static ContainerAccess plain(String handle, String kind, String name, Pos pos, IInventory inv) {
        return plain(handle, kind, name, pos, inv, null);
    }

    /** Builds a generic plain container view with optional fluid ports. */
    public static ContainerAccess plain(String handle, String kind, String name, Pos pos, IInventory inv,
        List<FluidPortAccess> fluidPorts) {
        List<SlotAccess> slots = new ArrayList<SlotAccess>();
        if (inv != null) {
            int size = inv.getSizeInventory();
            for (int i = 0; i < size; i++) {
                slots.add(new InventorySlotAccess(inv, i, handle, Roles.STORAGE, "slot " + i, true, true));
            }
        }
        List<PartInfo> parts = Collections.singletonList(new PartInfo(handle, name, "container"));
        return new McContainerAccess(
            handle,
            kind,
            name,
            pos,
            null,
            parts,
            slots,
            Collections.<String>emptyList(),
            fluidPorts);
    }

    /** Builds a Storage Drawers view with one live slot per physical drawer. */
    public static ContainerAccess drawers(String handle, String kind, String name, Pos pos, IDrawerGroup group) {
        List<SlotAccess> slots = new ArrayList<SlotAccess>();
        if (group != null) {
            int count = group.getDrawerCount();
            for (int i = 0; i < count; i++) {
                if (!group.isDrawerEnabled(i)) continue;
                IDrawer drawer = group.getDrawer(i);
                if (drawer == null) continue;
                slots.add(new DrawerSlotAccess(drawer, i, handle, Roles.STORAGE, "slot " + i, true, true));
            }
        }
        List<PartInfo> parts = Collections.singletonList(new PartInfo(handle, name, "container"));
        return new McContainerAccess(
            handle,
            kind,
            name,
            pos,
            null,
            parts,
            slots,
            Collections.<String>emptyList(),
            Collections.<FluidPortAccess>emptyList());
    }
}
