package com.koracan.tea.mc;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import net.minecraft.block.Block;
import net.minecraft.block.BlockChest;
import net.minecraft.inventory.IInventory;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.StatCollector;
import net.minecraftforge.fluids.FluidStack;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.jaquadro.minecraft.storagedrawers.api.storage.IDrawerGroup;
import com.koracan.tea.TeaMod;
import com.koracan.tea.ThrottledLog;
import com.koracan.tea.model.CircuitSlotAccess;
import com.koracan.tea.model.ContainerAccess;
import com.koracan.tea.model.FluidPortAccess;
import com.koracan.tea.model.MachineState;
import com.koracan.tea.model.PartInfo;
import com.koracan.tea.model.Pos;
import com.koracan.tea.model.Roles;
import com.koracan.tea.model.SlotAccess;

import appeng.api.networking.IGridHost;
import appeng.api.parts.IPartHost;
import gregtech.api.interfaces.IConfigurationCircuitSupport;
import gregtech.api.interfaces.metatileentity.IMetaTileEntity;
import gregtech.api.interfaces.tileentity.IGregTechTileEntity;
import gregtech.api.interfaces.tileentity.RecipeMapWorkable;
import gregtech.api.metatileentity.BaseMetaPipeEntity;
import gregtech.api.metatileentity.MetaPipeEntity;
import gregtech.api.metatileentity.MetaTileEntity;
import gregtech.api.metatileentity.implementations.MTEBasicMachine;
import gregtech.api.metatileentity.implementations.MTEHatch;
import gregtech.api.metatileentity.implementations.MTEHatchCokeOven;
import gregtech.api.metatileentity.implementations.MTEHatchInput;
import gregtech.api.metatileentity.implementations.MTEHatchInputBus;
import gregtech.api.metatileentity.implementations.MTEHatchOutput;
import gregtech.api.metatileentity.implementations.MTEHatchOutputBus;
import gregtech.api.metatileentity.implementations.MTEMultiBlockBase;
import gregtech.api.recipe.RecipeMap;
import gregtech.common.tileentities.machines.multi.MTECokeOven;
import gtPlusPlus.xmod.gregtech.api.metatileentity.implementations.base.MTESteamMultiBlockBase;

/** Builds live {@link ContainerAccess} views from Minecraft/GT tile entities. Tick thread only. */
final class McAccessBuilder {

    private static final ThrottledLog ACCESS_WARN = new ThrottledLog();
    private static volatile Field cokeHatchesField;
    private static volatile boolean cokeHatchesFieldResolved;

    private McAccessBuilder() {}

    // ---------------------------------------------------------------------
    // Open / classify
    // ---------------------------------------------------------------------

    static ContainerAccess buildOpenAccess(String handle, Pos pos, TileEntity te) {
        if (te == null || handle == null) return null;
        if (te instanceof BaseMetaPipeEntity) return null;
        boolean machineHandle = handle.startsWith(McHandleRegistry.MACHINE_PREFIX);
        boolean physicalHandle = handle.startsWith(McHandleRegistry.CONTAINER_PREFIX);
        if (te instanceof IGregTechTileEntity) {
            IGregTechTileEntity base = (IGregTechTileEntity) te;
            IMetaTileEntity mte = base.getMetaTileEntity();
            if (mte == null) return null;
            if (mte instanceof MetaPipeEntity) return null;
            if (mte instanceof MTEMultiBlockBase) {
                if (!machineHandle) {
                    return buildControllerPart(handle, pos, base, mte);
                }
                return buildMultiBlock(handle, pos, base, (MTEMultiBlockBase) mte);
            }
            if (mte instanceof MTEHatch) {
                if (machineHandle) return null;
                return buildHatchPart(handle, pos, base, mte);
            }
            if (base.getSizeInventory() <= 0 && !McMteFluidPorts.hasMteFluid(mte)) return null;
            if (!machineHandle && !physicalHandle) return null;
            return buildGtMachine(handle, pos, base, mte);
        }
        if (isAeTile(te)) return null;
        boolean inventory = te instanceof IInventory;
        boolean fluid = McFluidPorts.isFluidTile(te);
        if (!inventory && !fluid) return null;
        if (!physicalHandle) return null;
        if (inventory) {
            Block block = te.getBlockType();
            String kind = block instanceof BlockChest ? "chest" : "container";
            String name = inventoryName((IInventory) te, te);
            if (te instanceof IDrawerGroup) {
                return McContainerAccess.drawers(handle, kind, name, pos, (IDrawerGroup) te);
            }
            return buildPlain(handle, kind, name, pos, (IInventory) te, te);
        }
        String name = tileName(te);
        List<FluidPortAccess> ports = new ArrayList<FluidPortAccess>();
        McFluidPorts.appendTilePorts(ports, handle, "fluid", te);
        List<PartInfo> parts = Collections.singletonList(new PartInfo(handle, name, "container"));
        return new McContainerAccess(
            handle,
            "fluid",
            name,
            pos,
            null,
            parts,
            Collections.<SlotAccess>emptyList(),
            Collections.<String>emptyList(),
            ports);
    }

    static boolean isAeTile(TileEntity te) {
        if (te instanceof IGridHost || te instanceof IPartHost) return true;
        String name = te.getClass()
            .getName();
        return name.startsWith("appeng.");
    }

    // ---------------------------------------------------------------------
    // Plain containers
    // ---------------------------------------------------------------------

    static ContainerAccess buildPlain(String handle, String kind, String name, Pos pos, IInventory inv) {
        return McContainerAccess.plain(handle, kind, name, pos, inv);
    }

    static ContainerAccess buildPlain(String handle, String kind, String name, Pos pos, IInventory inv, TileEntity te) {
        List<FluidPortAccess> ports = new ArrayList<FluidPortAccess>();
        if (te != null && McFluidPorts.isFluidTile(te)) {
            McFluidPorts.appendTilePorts(ports, handle, "fluid", te);
        }
        return McContainerAccess.plain(handle, kind, name, pos, inv, ports);
    }

    // ---------------------------------------------------------------------
    // GT single block machines
    // ---------------------------------------------------------------------

    static ContainerAccess buildGtMachine(String handle, Pos pos, IGregTechTileEntity base, IMetaTileEntity mte) {
        String name = gtName(mte);
        String controllerHandle = McHandleRegistry.containerHandle(pos);
        List<PartInfo> parts = new ArrayList<PartInfo>();
        parts.add(new PartInfo(controllerHandle, name, "controller"));
        List<SlotAccess> slots = new ArrayList<SlotAccess>();
        List<CircuitSlotAccess> circuits = new ArrayList<CircuitSlotAccess>();
        List<FluidPortAccess> fluidPorts = new ArrayList<FluidPortAccess>();
        addCircuit(circuits, controllerHandle, "controller circuit", base, mte);
        McMteFluidPorts.appendMtePorts(fluidPorts, controllerHandle, null, "fluid", mte);
        IInventory inv = base;
        int size = inv.getSizeInventory();
        if (mte instanceof MTEBasicMachine) {
            MTEBasicMachine machine = (MTEBasicMachine) mte;
            int inputStart = machine.getInputSlot();
            int inputEnd = inputStart + machine.mInputSlotCount;
            int outputStart = machine.getOutputSlot();
            int outputEnd = outputStart + machine.mOutputItems.length;
            for (int i = 0; i < size; i++) {
                String role;
                String label;
                boolean canInsert;
                boolean canExtract;
                if (i >= inputStart && i < inputEnd) {
                    role = Roles.INPUT;
                    label = "input slot " + (i - inputStart);
                    canInsert = true;
                    canExtract = true;
                } else if (i >= outputStart && i < outputEnd) {
                    role = Roles.OUTPUT;
                    label = "output slot " + (i - outputStart);
                    canInsert = false;
                    canExtract = true;
                } else {
                    role = Roles.OTHER;
                    label = "other slot " + i;
                    canInsert = true;
                    canExtract = true;
                }
                slots.add(new InventorySlotAccess(inv, i, controllerHandle, role, label, canInsert, canExtract));
            }
        } else {
            for (int i = 0; i < size; i++) {
                boolean valid = mte.isValidSlot(i);
                String role = valid ? Roles.STORAGE : Roles.OTHER;
                String label = (valid ? "slot " : "other slot ") + i;
                slots.add(new InventorySlotAccess(inv, i, controllerHandle, role, label, true, true));
            }
        }
        boolean fluidOnly = base.getSizeInventory() <= 0 && !fluidPorts.isEmpty();
        String kind = fluidOnly ? "fluid" : "machine";
        MachineState state = fluidOnly ? null : machineState(base, mte);
        return new McContainerAccess(
            handle,
            kind,
            name,
            pos,
            state,
            parts,
            slots,
            recipeMapIds(mte),
            fluidPorts,
            circuits);
    }

    // ---------------------------------------------------------------------
    // GT multiblocks
    // ---------------------------------------------------------------------

    static ContainerAccess buildMultiBlock(String handle, Pos pos, IGregTechTileEntity base, MTEMultiBlockBase mb) {
        String name = gtName(mb);
        String controllerHandle = McHandleRegistry.containerHandle(pos);
        List<PartInfo> parts = new ArrayList<PartInfo>();
        parts.add(new PartInfo(controllerHandle, name, "controller"));
        List<SlotAccess> slots = new ArrayList<SlotAccess>();
        List<CircuitSlotAccess> circuits = new ArrayList<CircuitSlotAccess>();
        List<FluidPortAccess> fluidPorts = new ArrayList<FluidPortAccess>();
        addCircuit(circuits, controllerHandle, "controller circuit", base, mb);

        if (mb instanceof MTECokeOven) {
            IInventory controllerInv = base;
            if (controllerInv.getSizeInventory() > MTECokeOven.INPUT_SLOT) {
                slots.add(
                    new InventorySlotAccess(
                        controllerInv,
                        MTECokeOven.INPUT_SLOT,
                        controllerHandle,
                        Roles.INPUT,
                        "controller input slot " + MTECokeOven.INPUT_SLOT,
                        true,
                        true));
            }
            if (controllerInv.getSizeInventory() > MTECokeOven.OUTPUT_SLOT) {
                slots.add(
                    new InventorySlotAccess(
                        controllerInv,
                        MTECokeOven.OUTPUT_SLOT,
                        controllerHandle,
                        Roles.OUTPUT,
                        "controller output slot " + MTECokeOven.OUTPUT_SLOT,
                        false,
                        true));
            }
        }

        int inputBusIndex = 0;
        if (mb.mInputBusses != null) {
            for (MTEHatchInputBus bus : mb.mInputBusses) {
                if (bus == null) continue;
                addBusSlots(parts, slots, circuits, pos.dim, bus, inputBusIndex, true);
                inputBusIndex++;
            }
        }

        int inputHatchIndex = 0;
        if (mb.mInputHatches != null) {
            for (MTEHatchInput hatch : mb.mInputHatches) {
                if (hatch == null) continue;
                String hHandle = hatchHandle(pos, hatch);
                if (hHandle == null) continue;
                addPartIfMissing(parts, new PartInfo(hHandle, gtName(hatch), "hatch"));
                addCircuit(
                    circuits,
                    hHandle,
                    "input hatch " + inputHatchIndex + " circuit",
                    hatch.getBaseMetaTileEntity(),
                    hatch);
                McMteFluidPorts
                    .appendMtePorts(fluidPorts, hHandle, Roles.INPUT, "input hatch " + inputHatchIndex, hatch);
                inputHatchIndex++;
            }
        }
        int outputHatchIndex = 0;
        if (mb.mOutputHatches != null) {
            for (MTEHatchOutput hatch : mb.mOutputHatches) {
                if (hatch == null) continue;
                String hHandle = hatchHandle(pos, hatch);
                if (hHandle == null) continue;
                addPartIfMissing(parts, new PartInfo(hHandle, gtName(hatch), "hatch"));
                addCircuit(
                    circuits,
                    hHandle,
                    "output hatch " + outputHatchIndex + " circuit",
                    hatch.getBaseMetaTileEntity(),
                    hatch);
                McMteFluidPorts
                    .appendMtePorts(fluidPorts, hHandle, Roles.OUTPUT, "output hatch " + outputHatchIndex, hatch);
                outputHatchIndex++;
            }
        }
        int outputBusIndex = 0;
        if (mb.mOutputBusses != null) {
            for (MTEHatchOutputBus bus : mb.mOutputBusses) {
                if (bus == null) continue;
                addBusSlots(parts, slots, circuits, pos.dim, bus, outputBusIndex, false);
                outputBusIndex++;
            }
        }

        if (mb instanceof MTESteamMultiBlockBase) {
            MTESteamMultiBlockBase<?> steam = (MTESteamMultiBlockBase<?>) mb;
            int steamInputBusIndex = 0;
            if (steam.mSteamInputs != null) {
                for (MTEHatchInputBus bus : steam.mSteamInputs) {
                    if (bus == null) continue;
                    addBusSlots(parts, slots, circuits, pos.dim, bus, steamInputBusIndex, true);
                    steamInputBusIndex++;
                }
            }
            int steamInputHatchIndex = 0;
            if (steam.mSteamInputFluids != null) {
                for (MTEHatch hatch : steam.mSteamInputFluids) {
                    if (hatch == null) continue;
                    String hHandle = hatchHandle(pos, hatch);
                    if (hHandle == null) continue;
                    addPartIfMissing(parts, new PartInfo(hHandle, gtName(hatch), "hatch"));
                    addCircuit(
                        circuits,
                        hHandle,
                        "steam input hatch " + steamInputHatchIndex + " circuit",
                        hatch.getBaseMetaTileEntity(),
                        hatch);
                    McMteFluidPorts
                        .appendMtePorts(fluidPorts, hHandle, Roles.INPUT, "input hatch " + steamInputHatchIndex, hatch);
                    steamInputHatchIndex++;
                }
            }
            int steamOutputBusIndex = 0;
            if (steam.mSteamOutputs != null) {
                for (MTEHatchOutputBus bus : steam.mSteamOutputs) {
                    if (bus == null) continue;
                    addBusSlots(parts, slots, circuits, pos.dim, bus, steamOutputBusIndex, false);
                    steamOutputBusIndex++;
                }
            }
        }

        if (mb instanceof MTECokeOven) {
            int hatchIndex = 0;
            for (MTEHatchCokeOven hatch : cokeOvenHatches((MTECokeOven) mb)) {
                IGregTechTileEntity hbase = hatch.getBaseMetaTileEntity();
                if (hbase == null) continue;
                Pos hpos = new Pos(pos.dim, hbase.getXCoord(), hbase.getYCoord(), hbase.getZCoord());
                String hHandle = McHandleRegistry.containerHandle(hpos);
                String hName = gtName(hatch);
                parts.add(new PartInfo(hHandle, hName, "hatch"));
                boolean input = hatch.isInput();
                String role = input ? Roles.INPUT : Roles.OUTPUT;
                addCircuit(
                    circuits,
                    hHandle,
                    (input ? "input hatch " : "output hatch ") + hatchIndex + " circuit",
                    hbase,
                    hatch);
                McMteFluidPorts.appendMtePorts(
                    fluidPorts,
                    hHandle,
                    role,
                    (input ? "input hatch " : "output hatch ") + hatchIndex,
                    hatch);
                int hsize = hbase.getSizeInventory();
                for (int i = 0; i < hsize; i++) {
                    if (!hatch.isValidSlot(i)) continue;
                    String label = (input ? "input hatch " : "output hatch ") + hatchIndex + " slot " + i;
                    slots.add(new InventorySlotAccess(hbase, i, hHandle, role, label, input, true));
                }
                hatchIndex++;
            }
        }

        McMteFluidPorts.appendMtePorts(
            fluidPorts,
            controllerHandle,
            mb instanceof MTECokeOven ? Roles.OUTPUT : null,
            "controller",
            mb);

        MachineState state = multiBlockState(base, mb);
        return new McContainerAccess(
            handle,
            "multiblock",
            name,
            pos,
            state,
            parts,
            slots,
            recipeMapIds(mb),
            fluidPorts,
            circuits);
    }

    static ContainerAccess buildControllerPart(String handle, Pos pos, IGregTechTileEntity base, IMetaTileEntity mte) {
        String name = gtName(mte);
        List<PartInfo> parts = Collections.singletonList(new PartInfo(handle, name, "controller"));
        List<SlotAccess> slots = new ArrayList<SlotAccess>();
        List<CircuitSlotAccess> circuits = new ArrayList<CircuitSlotAccess>();
        List<FluidPortAccess> fluidPorts = new ArrayList<FluidPortAccess>();
        addCircuit(circuits, handle, "controller circuit", base, mte);
        McMteFluidPorts.appendMtePorts(fluidPorts, handle, null, "controller", mte);
        if (mte instanceof MTECokeOven) {
            IInventory inv = base;
            if (inv.getSizeInventory() > MTECokeOven.INPUT_SLOT) {
                slots.add(
                    new InventorySlotAccess(
                        inv,
                        MTECokeOven.INPUT_SLOT,
                        handle,
                        Roles.INPUT,
                        "controller input slot " + MTECokeOven.INPUT_SLOT,
                        true,
                        true));
            }
            if (inv.getSizeInventory() > MTECokeOven.OUTPUT_SLOT) {
                slots.add(
                    new InventorySlotAccess(
                        inv,
                        MTECokeOven.OUTPUT_SLOT,
                        handle,
                        Roles.OUTPUT,
                        "controller output slot " + MTECokeOven.OUTPUT_SLOT,
                        false,
                        true));
            }
        }
        return new McContainerAccess(
            handle,
            "container",
            name,
            pos,
            null,
            parts,
            slots,
            Collections.<String>emptyList(),
            fluidPorts,
            circuits);
    }

    static ContainerAccess buildHatchPart(String handle, Pos pos, IGregTechTileEntity base, IMetaTileEntity mte) {
        String name = gtName(mte);
        String pkind = partKind(mte);
        String role;
        boolean canInsert;
        boolean canExtract;
        if (mte instanceof MTEHatchInputBus) {
            role = Roles.INPUT;
            canInsert = true;
            canExtract = true;
        } else if (mte instanceof MTEHatchOutputBus) {
            role = Roles.OUTPUT;
            canInsert = false;
            canExtract = true;
        } else if (mte instanceof MTEHatchCokeOven) {
            boolean input = ((MTEHatchCokeOven) mte).isInput();
            role = input ? Roles.INPUT : Roles.OUTPUT;
            canInsert = input;
            canExtract = true;
        } else {
            role = Roles.STORAGE;
            canInsert = true;
            canExtract = true;
        }
        List<PartInfo> parts = Collections.singletonList(new PartInfo(handle, name, pkind));
        List<SlotAccess> slots = new ArrayList<SlotAccess>();
        List<CircuitSlotAccess> circuits = new ArrayList<CircuitSlotAccess>();
        List<FluidPortAccess> fluidPorts = new ArrayList<FluidPortAccess>();
        addCircuit(circuits, handle, pkind + " circuit", base, mte);
        McMteFluidPorts.appendMtePorts(fluidPorts, handle, null, "fluid", mte);
        IInventory inv = base;
        int size = inv.getSizeInventory();
        for (int i = 0; i < size; i++) {
            if (!mte.isValidSlot(i)) continue;
            String label = pkind + " slot " + i;
            slots.add(new InventorySlotAccess(inv, i, handle, role, label, canInsert, canExtract));
        }
        return new McContainerAccess(
            handle,
            "container",
            name,
            pos,
            null,
            parts,
            slots,
            Collections.<String>emptyList(),
            fluidPorts,
            circuits);
    }

    private static void addBusSlots(List<PartInfo> parts, List<SlotAccess> slots, List<CircuitSlotAccess> circuits,
        int dim, IMetaTileEntity busMte, int busNumber, boolean input) {
        IGregTechTileEntity bbase = busMte.getBaseMetaTileEntity();
        if (bbase == null) return;
        Pos bpos = new Pos(dim, bbase.getXCoord(), bbase.getYCoord(), bbase.getZCoord());
        String bHandle = McHandleRegistry.containerHandle(bpos);
        String bName = gtName(busMte);
        parts.add(new PartInfo(bHandle, bName, "bus"));
        addCircuit(circuits, bHandle, (input ? "input bus " : "output bus ") + busNumber + " circuit", bbase, busMte);
        String role = input ? Roles.INPUT : Roles.OUTPUT;
        IInventory inv = bbase;
        int size = inv.getSizeInventory();
        for (int i = 0; i < size; i++) {
            if (!busMte.isValidSlot(i)) continue;
            String label = (input ? "input bus " : "output bus ") + busNumber + " slot " + i;
            slots.add(new InventorySlotAccess(inv, i, bHandle, role, label, input, true));
        }
    }

    private static void addCircuit(List<CircuitSlotAccess> circuits, String ownerHandle, String label,
        IGregTechTileEntity base, IMetaTileEntity mte) {
        if (circuits == null || base == null || mte == null) return;
        if (!(mte instanceof IConfigurationCircuitSupport)) return;
        IConfigurationCircuitSupport ccs = (IConfigurationCircuitSupport) mte;
        try {
            if (!ccs.allowSelectCircuit()) return;
            int slot = ccs.getCircuitSlot();
            if (slot < 0 || slot >= base.getSizeInventory()) return;
            String owner = ownerHandle == null ? "" : ownerHandle;
            for (CircuitSlotAccess existing : circuits) {
                if (existing == null) continue;
                if (existing.index() == slot && owner.equals(existing.ownerHandle())) return;
            }
            circuits.add(new McCircuitSlotAccess(base, slot, owner, label));
        } catch (RuntimeException e) {
            TeaMod.LOG.debug("access: failed to add circuit slot for " + ownerHandle, e);
        }
    }

    private static String hatchHandle(Pos controllerPos, IMetaTileEntity hatch) {
        IGregTechTileEntity hbase = hatch.getBaseMetaTileEntity();
        if (hbase == null) return null;
        Pos hpos = new Pos(controllerPos.dim, hbase.getXCoord(), hbase.getYCoord(), hbase.getZCoord());
        return McHandleRegistry.containerHandle(hpos);
    }

    private static void addPartIfMissing(List<PartInfo> parts, PartInfo part) {
        if (part == null) return;
        for (PartInfo existing : parts) {
            if (existing != null && existing.handle != null && existing.handle.equals(part.handle)) return;
        }
        parts.add(part);
    }

    // ---------------------------------------------------------------------
    // Machine state
    // ---------------------------------------------------------------------

    static MachineState multiBlockState(IGregTechTileEntity base, MTEMultiBlockBase mb) {
        boolean formed = mb.mMachine;
        int progress = mb.mProgresstime;
        int maxProgress = mb.mMaxProgresstime;
        boolean running = maxProgress > 0;
        boolean active = base.isActive();
        int errorId = mb.getErrorDisplayID();
        String error = "";
        if (!formed || (errorId & 64) != 0) {
            error = "structure incomplete";
        } else {
            error = maintenanceText(errorId);
        }
        String reason = !formed ? "structure incomplete" : (running ? "running" : "idle");
        JsonObject extra = new JsonObject();
        JsonArray fluids = new JsonArray();
        if (mb instanceof MTECokeOven) {
            MTECokeOven coke = (MTECokeOven) mb;
            addFluid(fluids, coke.getFluid(), MTECokeOven.FLUID_CAPACITY);
            for (MTEHatchCokeOven hatch : cokeOvenHatches(coke)) {
                int cap = hatch.getCapacity();
                if (cap <= 0) cap = MTEHatchCokeOven.FLUID_CAPACITY;
                addFluid(fluids, hatch.getFluid(), cap);
            }
        } else {
            if (mb.mInputHatches != null) {
                for (MTEHatchInput hatch : mb.mInputHatches) {
                    if (hatch != null) addFluid(fluids, hatch.getFluid(), hatch.getCapacity());
                }
            }
            if (mb.mOutputHatches != null) {
                for (MTEHatchOutput hatch : mb.mOutputHatches) {
                    if (hatch != null) addFluid(fluids, hatch.getFluid(), hatch.getCapacity());
                }
            }
            if (mb instanceof MTESteamMultiBlockBase) {
                MTESteamMultiBlockBase<?> steam = (MTESteamMultiBlockBase<?>) mb;
                if (steam.mSteamInputFluids != null) {
                    for (MTEHatch hatch : steam.mSteamInputFluids) {
                        if (hatch != null) addFluid(fluids, hatch.getFluid(), hatch.getCapacity());
                    }
                }
            }
        }
        if (fluids.size() > 0) extra.add("fluids", fluids);
        return new MachineState(formed, running, active, progress, maxProgress, error, reason, extra);
    }

    static MachineState machineState(IGregTechTileEntity base, IMetaTileEntity mte) {
        boolean formed = mte instanceof MetaTileEntity ? ((MetaTileEntity) mte).isValid()
            : base.getMetaTileEntity() == mte;
        int progress = base.getProgress();
        int maxProgress = base.getMaxProgress();
        boolean running = maxProgress > 0;
        boolean active = base.isActive();
        String reason = !formed ? "invalid" : (running ? "running" : "idle");
        JsonObject extra = new JsonObject();
        JsonArray fluids = new JsonArray();
        FluidStack fluid = mte.getFluid();
        if (fluid != null) addFluid(fluids, fluid, mte.getCapacity());
        if (fluids.size() > 0) extra.add("fluids", fluids);
        return new MachineState(formed, running, active, progress, maxProgress, "", reason, extra);
    }

    private static String maintenanceText(int errorId) {
        List<String> missing = new ArrayList<String>();
        if ((errorId & 1) != 0) missing.add("wrench");
        if ((errorId & 2) != 0) missing.add("screwdriver");
        if ((errorId & 4) != 0) missing.add("soft mallet");
        if ((errorId & 8) != 0) missing.add("hard hammer");
        if ((errorId & 16) != 0) missing.add("soldering tool");
        if ((errorId & 32) != 0) missing.add("crowbar");
        if (missing.isEmpty()) return "";
        StringBuilder sb = new StringBuilder("maintenance: ");
        for (int i = 0; i < missing.size(); i++) {
            if (i > 0) sb.append(", ");
            sb.append(missing.get(i));
        }
        return sb.toString();
    }

    private static void addFluid(JsonArray fluids, FluidStack stack, int capacity) {
        if (stack == null || stack.getFluid() == null) return;
        JsonObject o = new JsonObject();
        o.addProperty(
            "fluid",
            stack.getFluid()
                .getName());
        o.addProperty("amount", stack.amount);
        if (capacity > 0) o.addProperty("capacity", capacity);
        fluids.add(o);
    }

    // ---------------------------------------------------------------------
    // Misc helpers
    // ---------------------------------------------------------------------

    static List<String> recipeMapIds(IMetaTileEntity mte) {
        RecipeMap<?> map = null;
        if (mte instanceof MTEMultiBlockBase) {
            map = ((MTEMultiBlockBase) mte).getRecipeMap();
        } else if (mte instanceof RecipeMapWorkable) {
            map = ((RecipeMapWorkable) mte).getRecipeMap();
        } else if (mte instanceof MTEBasicMachine) {
            map = ((MTEBasicMachine) mte).getRecipeMap();
        } else {
            try {
                Method m = mte.getClass()
                    .getMethod("getRecipeMap");
                Object result = m.invoke(mte);
                if (result instanceof RecipeMap) {
                    @SuppressWarnings("unchecked")
                    RecipeMap<?> cast = (RecipeMap<?>) result;
                    map = cast;
                }
            } catch (Throwable e) {
                ACCESS_WARN.warn(
                    "access: failed to reflect recipe map from " + mte.getClass()
                        .getName(),
                    e);
            }
        }
        if (map == null) return Collections.emptyList();
        String id = map.unlocalizedName;
        if (id == null || id.isEmpty()) id = map.toString();
        return Collections.singletonList(id);
    }

    static String gtName(IMetaTileEntity mte) {
        if (mte == null) return "";
        try {
            String n = mte.getLocalName();
            if (n != null && !n.isEmpty()) return n;
        } catch (RuntimeException e) {
            TeaMod.LOG.debug("access: failed to read machine local name", e);
        }
        try {
            String n = mte.getInventoryName();
            if (n != null && !n.isEmpty()) return n;
        } catch (RuntimeException e) {
            TeaMod.LOG.debug("access: failed to read machine inventory name", e);
        }
        String meta = mte.getMetaName();
        return meta == null ? mte.getClass()
            .getSimpleName() : meta;
    }

    static String inventoryName(IInventory inv, TileEntity te) {
        try {
            String raw = inv.getInventoryName();
            if (raw != null && !raw.isEmpty()) {
                if (inv.hasCustomInventoryName()) return raw;
                String translated = StatCollector.translateToLocal(raw);
                if (translated != null && !translated.isEmpty() && !translated.equals(raw)) return translated;
                return raw;
            }
        } catch (RuntimeException e) {
            TeaMod.LOG.debug("access: failed to read inventory name", e);
        }
        try {
            Block block = te == null ? null : te.getBlockType();
            if (block != null) {
                String n = block.getLocalizedName();
                if (n != null && !n.isEmpty()) return n;
            }
        } catch (RuntimeException e) {
            TeaMod.LOG.debug("access: failed to read block localized name", e);
        }
        return te == null ? ""
            : te.getClass()
                .getSimpleName();
    }

    static String tileName(TileEntity te) {
        try {
            Block block = te == null ? null : te.getBlockType();
            if (block != null) {
                String n = block.getLocalizedName();
                if (n != null && !n.isEmpty()) return n;
            }
        } catch (RuntimeException e) {
            TeaMod.LOG.debug("access: failed to read tile block localized name", e);
        }
        return te == null ? ""
            : te.getClass()
                .getSimpleName();
    }

    static String partKind(IMetaTileEntity mte) {
        if (mte instanceof MTEHatchInputBus || mte instanceof MTEHatchOutputBus) return "bus";
        if (mte instanceof MTEHatch) return "hatch";
        return "part";
    }

    static List<MTEHatchCokeOven> cokeOvenHatches(MTECokeOven coke) {
        if (coke == null) return Collections.emptyList();
        try {
            Field field = resolveCokeHatchesField(coke.getClass());
            if (field == null) return Collections.emptyList();
            Object value = field.get(coke);
            if (!(value instanceof List)) return Collections.emptyList();
            List<MTEHatchCokeOven> out = new ArrayList<MTEHatchCokeOven>();
            for (Object o : (List<?>) value) {
                if (o instanceof MTEHatchCokeOven) out.add((MTEHatchCokeOven) o);
            }
            return out;
        } catch (Exception e) {
            ACCESS_WARN.warn("access: failed to read coke oven hatches", e);
            return Collections.emptyList();
        }
    }

    private static Field resolveCokeHatchesField(Class<?> cokeClass) throws NoSuchFieldException {
        Field cached = cokeHatchesField;
        if (cokeHatchesFieldResolved) return cached;
        synchronized (McAccessBuilder.class) {
            if (cokeHatchesFieldResolved) return cokeHatchesField;
            Field found = null;
            for (Class<?> c = cokeClass; c != null && c != Object.class; c = c.getSuperclass()) {
                try {
                    found = c.getDeclaredField("hatches");
                    break;
                } catch (NoSuchFieldException e) {
                    TeaMod.LOG.debug("access: coke oven hatches field not found on " + c.getName(), e);
                }
            }
            if (found == null) {
                for (Field f : cokeClass.getDeclaredFields()) {
                    if (List.class.isAssignableFrom(f.getType())) {
                        found = f;
                        break;
                    }
                }
            }
            if (found != null) {
                found.setAccessible(true);
            }
            cokeHatchesField = found;
            cokeHatchesFieldResolved = true;
            return found;
        }
    }

}
