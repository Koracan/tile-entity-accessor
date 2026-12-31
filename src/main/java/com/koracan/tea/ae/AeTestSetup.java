package com.koracan.tea.ae;

import java.util.Locale;

import net.minecraft.block.Block;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.init.Blocks;
import net.minecraft.init.Items;
import net.minecraft.inventory.IInventory;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.tileentity.TileEntityChest;
import net.minecraft.world.World;
import net.minecraft.world.WorldServer;
import net.minecraftforge.common.util.FakePlayerFactory;
import net.minecraftforge.common.util.ForgeDirection;

import com.google.common.base.Optional;
import com.koracan.tea.TeaMod;

import appeng.api.AEApi;
import appeng.api.definitions.IBlockDefinition;
import appeng.api.definitions.IItemDefinition;
import appeng.api.parts.IPart;
import appeng.api.parts.IPartHost;
import appeng.api.parts.IPartItem;
import appeng.api.util.AEColor;
import appeng.tile.crafting.TileCraftingStorageTile;
import appeng.tile.crafting.TileMolecularAssembler;
import appeng.tile.misc.TileInterface;
import appeng.tile.storage.TileDrive;

/**
 * Best-effort programmatic construction of a powered AE2 test network for v1/v2 end-to-end tests.
 * <p>
 * Layout relative to the anchor {@code (x, y, z)}:
 * <ul>
 * <li>{@code (x, y, z)} - ME Controller</li>
 * <li>{@code (x + 1, y, z)} - Creative Energy Cell</li>
 * <li>{@code (x - 1, y, z)} - ME Drive containing a 1k ME storage cell in slot 0</li>
 * <li>{@code (x + 1, y + 1, z)} - 1k Crafting Storage block (single-block crafting CPU)</li>
 * <li>{@code (x - 1, y + 1, z)} - ME Interface block (pattern provider), also adjacent to the cable bus</li>
 * <li>{@code (x - 1, y + 2, z)} - Molecular Assembler, adjacent to the interface</li>
 * <li>{@code (x, y + 1, z)} - Cable Bus block holding a Storage Bus on its UP face</li>
 * <li>{@code (x, y + 2, z)} - Chest with 16 coal (slot 0) and 64 blank patterns (slot 1), adjacent to the Storage
 * Bus</li>
 * <li>{@code (x, y + 1, z + 1)} - left empty for e2e: tank slot on the SOUTH face of the cable bus</li>
 * </ul>
 * Requires y in [1, 252] so all offsets stay inside the build height. AE tiles run {@code onReady()} on the following
 * server tick, so the grid, CPU cluster and pattern provider settle one tick after
 * {@link #setup(World, int, int, int)}.
 */
public final class AeTestSetup {

    /** Anchor offsets for the blocks placed by {@link #setup(World, int, int, int)}. */
    public static final int CONTROLLER_DX = 0, CONTROLLER_DY = 0, CONTROLLER_DZ = 0;
    public static final int ENERGY_DX = 1, ENERGY_DY = 0, ENERGY_DZ = 0;
    public static final int DRIVE_DX = -1, DRIVE_DY = 0, DRIVE_DZ = 0;
    public static final int CPU_DX = 1, CPU_DY = 1, CPU_DZ = 0;
    public static final int INTERFACE_DX = -1, INTERFACE_DY = 1, INTERFACE_DZ = 0;
    public static final int ASSEMBLER_DX = -1, ASSEMBLER_DY = 2, ASSEMBLER_DZ = 0;
    public static final int CABLE_DX = 0, CABLE_DY = 1, CABLE_DZ = 0;
    public static final int CHEST_DX = 0, CHEST_DY = 2, CHEST_DZ = 0;
    public static final int FLUID_SLOT_DX = 0, FLUID_SLOT_DY = 1, FLUID_SLOT_DZ = 1;

    public static final int COAL_COUNT = 16;
    public static final int BLANK_PATTERN_COUNT = 64;

    /** Part names accepted by {@link #addPart(World, int, int, int, ForgeDirection, String)}. */
    public static final String PART_TYPES_USAGE = "storage_bus|fluid_storage_bus|import_bus|export_bus|interface|level_emitter|advanced_level_emitter";

    /** Fluid cell tiers accepted by {@link #addFluidStorageCell(World, int, int, int, String)}. */
    public static final String FLUID_CELL_TIERS = "1k|4k|16k|64k|256k|1024k|4096k|16384k";

    private static final String AE2FC_HOLDER_CLASS = "com.glodblock.github.loader.ItemAndBlockHolder";
    private static final String AE2FC_FLUID_STORAGE_BUS_ITEM_CLASS = "com.glodblock.github.common.item.ItemPartFluidStorageBus";
    private static final String AE2FC_FLUID_STORAGE_BUS_PART_CLASS = "com.glodblock.github.common.parts.PartFluidStorageBus";
    private static final String[] AE2FC_FLUID_STORAGE_BUS_ITEMS = { "ae2fc:part_fluid_storage_bus",
        "ae2fc:fluid_storage_bus", "ae2fc:item.ItemPartFluidStorageBus" };

    private AeTestSetup() {}

    /** Builds the AE2 test network anchored at {@code (x, y, z)} and logs every placed coordinate. */
    public static void setup(World world, int x, int y, int z) {
        if (world == null) {
            TeaMod.LOG.warn("AeTestSetup.setup: world is null");
            return;
        }
        if (world.isRemote) {
            TeaMod.LOG.warn("AeTestSetup.setup: refusing to run on client world");
            return;
        }
        if (y < 1 || y > 252) {
            TeaMod.LOG.warn("AeTestSetup.setup: y={} out of safe range [1, 252]", y);
            return;
        }

        int controllerX = x + CONTROLLER_DX, controllerY = y + CONTROLLER_DY, controllerZ = z + CONTROLLER_DZ;
        int energyX = x + ENERGY_DX, energyY = y + ENERGY_DY, energyZ = z + ENERGY_DZ;
        int driveX = x + DRIVE_DX, driveY = y + DRIVE_DY, driveZ = z + DRIVE_DZ;
        int cpuX = x + CPU_DX, cpuY = y + CPU_DY, cpuZ = z + CPU_DZ;
        int interfaceX = x + INTERFACE_DX, interfaceY = y + INTERFACE_DY, interfaceZ = z + INTERFACE_DZ;
        int assemblerX = x + ASSEMBLER_DX, assemblerY = y + ASSEMBLER_DY, assemblerZ = z + ASSEMBLER_DZ;
        int cableX = x + CABLE_DX, cableY = y + CABLE_DY, cableZ = z + CABLE_DZ;
        int chestX = x + CHEST_DX, chestY = y + CHEST_DY, chestZ = z + CHEST_DZ;
        int fluidX = x + FLUID_SLOT_DX, fluidY = y + FLUID_SLOT_DY, fluidZ = z + FLUID_SLOT_DZ;

        // Clear the target footprint first so repeated setup calls do not leave stale parts/tile entities around.
        clear(world, controllerX, controllerY, controllerZ);
        clear(world, energyX, energyY, energyZ);
        clear(world, driveX, driveY, driveZ);
        clear(world, cpuX, cpuY, cpuZ);
        clear(world, interfaceX, interfaceY, interfaceZ);
        clear(world, assemblerX, assemblerY, assemblerZ);
        clear(world, cableX, cableY, cableZ);
        clear(world, chestX, chestY, chestZ);
        clear(world, fluidX, fluidY, fluidZ);

        boolean controllerOk = placeBlock(
            world,
            controllerX,
            controllerY,
            controllerZ,
            AEApi.instance()
                .definitions()
                .blocks()
                .controller(),
            "ME Controller");
        boolean energyOk = placeBlock(
            world,
            energyX,
            energyY,
            energyZ,
            AEApi.instance()
                .definitions()
                .blocks()
                .energyCellCreative(),
            "Creative Energy Cell");
        boolean driveOk = placeBlock(
            world,
            driveX,
            driveY,
            driveZ,
            AEApi.instance()
                .definitions()
                .blocks()
                .drive(),
            "ME Drive");
        boolean cpuBlockOk = placeBlock(
            world,
            cpuX,
            cpuY,
            cpuZ,
            AEApi.instance()
                .definitions()
                .blocks()
                .craftingStorage1k(),
            "1k Crafting Storage");
        boolean interfaceBlockOk = placeBlock(
            world,
            interfaceX,
            interfaceY,
            interfaceZ,
            AEApi.instance()
                .definitions()
                .blocks()
                .iface(),
            "ME Interface");
        boolean assemblerBlockOk = placeBlock(
            world,
            assemblerX,
            assemblerY,
            assemblerZ,
            AEApi.instance()
                .definitions()
                .blocks()
                .molecularAssembler(),
            "Molecular Assembler");
        boolean cableOk = placeBlock(
            world,
            cableX,
            cableY,
            cableZ,
            AEApi.instance()
                .definitions()
                .blocks()
                .multiPart(),
            "Cable Bus");
        boolean chestOk = placeChest(world, chestX, chestY, chestZ);

        EntityPlayer actor = fakePlayer(world);
        boolean cellOk = driveOk && insertStorageCell(world, driveX, driveY, driveZ);
        boolean cablePartOk = cableOk && addCenterCable(world, cableX, cableY, cableZ, actor);
        boolean storageBusOk = cablePartOk && chestOk
            && addStorageBus(world, cableX, cableY, cableZ, ForgeDirection.UP, actor);

        TileEntity cpuTe = world.getTileEntity(cpuX, cpuY, cpuZ);
        boolean cpuTileOk = cpuBlockOk && cpuTe instanceof TileCraftingStorageTile;
        long cpuBytes = cpuTileOk ? ((TileCraftingStorageTile) cpuTe).getStorageBytes() : 0L;
        TileEntity interfaceTe = world.getTileEntity(interfaceX, interfaceY, interfaceZ);
        boolean interfaceTileOk = interfaceBlockOk && interfaceTe instanceof TileInterface;
        TileEntity assemblerTe = world.getTileEntity(assemblerX, assemblerY, assemblerZ);
        boolean assemblerTileOk = assemblerBlockOk && assemblerTe instanceof TileMolecularAssembler;
        boolean blankPatternsOk = chestOk && insertBlankPatterns(world, chestX, chestY, chestZ);
        boolean fluidSlotFree = world.isAirBlock(fluidX, fluidY, fluidZ);

        TeaMod.LOG.info(
            "AeTestSetup: dim={} anchor=({},{},{}) controller@({},{},{})={} energy@({},{},{})={} drive@({},{},{})={} cpu1k@({},{},{})={} interface@({},{},{})={} assembler@({},{},{})={} cable@({},{},{})={} chest@({},{},{})={} cell={} cablePart={} storageBus={} cpuTile={} interfaceTile={} assemblerTile={} blankPatterns={} fluidSlot@({},{},{})Free={}",
            world.provider.dimensionId,
            x,
            y,
            z,
            controllerX,
            controllerY,
            controllerZ,
            controllerOk,
            energyX,
            energyY,
            energyZ,
            energyOk,
            driveX,
            driveY,
            driveZ,
            driveOk,
            cpuX,
            cpuY,
            cpuZ,
            cpuBlockOk,
            interfaceX,
            interfaceY,
            interfaceZ,
            interfaceBlockOk,
            assemblerX,
            assemblerY,
            assemblerZ,
            assemblerBlockOk,
            cableX,
            cableY,
            cableZ,
            cableOk,
            chestX,
            chestY,
            chestZ,
            chestOk,
            cellOk,
            cablePartOk,
            storageBusOk,
            cpuTileOk,
            interfaceTileOk,
            assemblerTileOk,
            blankPatternsOk,
            fluidX,
            fluidY,
            fluidZ,
            fluidSlotFree);
        TeaMod.LOG.info(
            "AeTestSetup: craftingCPU storage=1k at ({},{},{}) tile={} storageBytes={} (single-block cluster forms on AE tile init tick)",
            cpuX,
            cpuY,
            cpuZ,
            cpuTileOk,
            cpuBytes);
        TeaMod.LOG.info(
            "AeTestSetup: patternProvider interface at ({},{},{}) tile={} class={} assembler adjacent at ({},{},{}) tile={} class={}",
            interfaceX,
            interfaceY,
            interfaceZ,
            interfaceTileOk,
            interfaceTe == null ? "null"
                : interfaceTe.getClass()
                    .getName(),
            assemblerX,
            assemblerY,
            assemblerZ,
            assemblerTileOk,
            assemblerTe == null ? "null"
                : assemblerTe.getClass()
                    .getName());
        TeaMod.LOG.info(
            "AeTestSetup: cable@({},{},{}) has UP=storage_bus->chest and SOUTH=free for tank; tankSlot@({},{},{}) free={} fluidStorageBusHint='/teadebug addpart {} {} {} south fluid_storage_bus' tankHint='/tea debug tank {} {} {} water 1000'",
            cableX,
            cableY,
            cableZ,
            fluidX,
            fluidY,
            fluidZ,
            fluidSlotFree,
            cableX,
            cableY,
            cableZ,
            fluidX,
            fluidY,
            fluidZ);
    }

    private static void clear(World world, int x, int y, int z) {
        try {
            if (!world.isAirBlock(x, y, z)) {
                world.setBlockToAir(x, y, z);
            }
        } catch (RuntimeException e) {
            TeaMod.LOG.warn("AeTestSetup: failed to clear ({},{},{})", x, y, z, e);
        }
    }

    private static boolean placeBlock(World world, int x, int y, int z, IBlockDefinition definition, String label) {
        if (definition == null) {
            TeaMod.LOG.warn("AeTestSetup: block definition for {} is unavailable", label);
            return false;
        }
        Optional<Block> blockOpt = definition.maybeBlock();
        if (!blockOpt.isPresent()) {
            TeaMod.LOG.warn("AeTestSetup: block for {} is not enabled/registered", label);
            return false;
        }
        int meta = 0;
        Optional<ItemStack> stackOpt = definition.maybeStack(1);
        if (stackOpt.isPresent() && stackOpt.get() != null) {
            meta = stackOpt.get()
                .getItemDamage();
        }
        Block block = blockOpt.get();
        try {
            world.setBlock(x, y, z, block, meta, 3);
            boolean ok = world.getBlock(x, y, z) == block;
            if (!ok) {
                TeaMod.LOG.warn(
                    "AeTestSetup: failed to place {} at ({},{},{}) (block now {})",
                    label,
                    x,
                    y,
                    z,
                    world.getBlock(x, y, z));
            }
            return ok;
        } catch (RuntimeException e) {
            TeaMod.LOG.warn("AeTestSetup: exception placing {} at ({},{},{})", label, x, y, z, e);
            return false;
        }
    }

    private static boolean placeChest(World world, int x, int y, int z) {
        try {
            world.setBlock(x, y, z, Blocks.chest, 0, 3);
            TileEntity te = world.getTileEntity(x, y, z);
            if (!(te instanceof TileEntityChest)) {
                TeaMod.LOG.warn("AeTestSetup: chest tile entity missing at ({},{},{})", x, y, z);
                return false;
            }
            TileEntityChest chest = (TileEntityChest) te;
            chest.setInventorySlotContents(0, new ItemStack(Items.coal, COAL_COUNT, 0));
            chest.markDirty();
            TeaMod.LOG.info("AeTestSetup: placed chest with {}x minecraft:coal at ({},{},{})", COAL_COUNT, x, y, z);
            return true;
        } catch (RuntimeException e) {
            TeaMod.LOG.warn("AeTestSetup: exception placing chest at ({},{},{})", x, y, z, e);
            return false;
        }
    }

    /** Adds AE2 blank patterns to chest slot 1 so the storage bus exposes them to the network. */
    private static boolean insertBlankPatterns(World world, int x, int y, int z) {
        try {
            TileEntity te = world.getTileEntity(x, y, z);
            if (!(te instanceof TileEntityChest)) {
                TeaMod.LOG
                    .warn("AeTestSetup: chest tile entity missing at ({},{},{}) while seeding blank patterns", x, y, z);
                return false;
            }
            IItemDefinition blankDef;
            try {
                blankDef = AEApi.instance()
                    .definitions()
                    .materials()
                    .blankPattern();
            } catch (RuntimeException e) {
                TeaMod.LOG.warn("AeTestSetup: could not resolve AE2 blank pattern item definition", e);
                return false;
            }
            Optional<ItemStack> blankOpt = blankDef == null ? Optional.<ItemStack>absent() : blankDef.maybeStack(1);
            if (!blankOpt.isPresent() || blankOpt.get() == null
                || blankOpt.get()
                    .getItem() == null) {
                TeaMod.LOG.warn("AeTestSetup: AE2 blank pattern item stack unavailable");
                return false;
            }
            ItemStack blanks = blankOpt.get()
                .copy();
            blanks.stackSize = BLANK_PATTERN_COUNT;
            String registryName = String.valueOf(Item.itemRegistry.getNameForObject(blanks.getItem()));
            int meta = blanks.getItemDamage();
            TileEntityChest chest = (TileEntityChest) te;
            chest.setInventorySlotContents(1, blanks);
            chest.markDirty();
            ItemStack seeded = chest.getStackInSlot(1);
            boolean ok = seeded != null && seeded.stackSize == BLANK_PATTERN_COUNT;
            TeaMod.LOG.info(
                "AeTestSetup: chest@({},{},{}) seeded slot0={}x minecraft:coal meta=0 slot1={}x {} meta={} blankPatternsOk={}",
                x,
                y,
                z,
                COAL_COUNT,
                BLANK_PATTERN_COUNT,
                registryName,
                meta,
                ok);
            return ok;
        } catch (RuntimeException e) {
            TeaMod.LOG.warn("AeTestSetup: exception seeding blank patterns at ({},{},{})", x, y, z, e);
            return false;
        }
    }

    private static boolean insertStorageCell(World world, int x, int y, int z) {
        TileEntity te = world.getTileEntity(x, y, z);
        if (!(te instanceof TileDrive)) {
            TeaMod.LOG.warn("AeTestSetup: ME Drive tile entity missing at ({},{},{})", x, y, z);
            return false;
        }
        IItemDefinition cellDef = AEApi.instance()
            .definitions()
            .items()
            .cell1k();
        if (cellDef == null) {
            TeaMod.LOG.warn("AeTestSetup: 1k storage cell item definition unavailable");
            return false;
        }
        Optional<ItemStack> cellOpt = cellDef.maybeStack(1);
        if (!cellOpt.isPresent() || cellOpt.get() == null) {
            TeaMod.LOG.warn("AeTestSetup: 1k storage cell item stack unavailable");
            return false;
        }
        ItemStack cell = cellOpt.get();
        cell.stackSize = 1;
        IInventory inv = ((TileDrive) te).getInternalInventory();
        if (inv == null) {
            TeaMod.LOG.warn("AeTestSetup: ME Drive inventory unavailable at ({},{},{})", x, y, z);
            return false;
        }
        inv.setInventorySlotContents(0, cell);
        te.markDirty();
        TeaMod.LOG.info("AeTestSetup: inserted 1k ME storage cell into ME Drive slot 0 at ({},{},{})", x, y, z);
        return true;
    }

    public static EntityPlayer fakePlayer(World world) {
        try {
            if (world instanceof WorldServer) {
                return FakePlayerFactory.getMinecraft((WorldServer) world);
            }
        } catch (RuntimeException e) {
            TeaMod.LOG.warn("AeTestSetup: could not obtain fake player for part placement", e);
        }
        return null;
    }

    private static boolean addCenterCable(World world, int x, int y, int z, EntityPlayer actor) {
        TileEntity te = world.getTileEntity(x, y, z);
        if (!(te instanceof IPartHost)) {
            TeaMod.LOG.warn("AeTestSetup: cable bus host tile entity missing at ({},{},{})", x, y, z);
            return false;
        }
        ItemStack cable;
        try {
            cable = AEApi.instance()
                .definitions()
                .parts()
                .cableGlass()
                .stack(AEColor.Transparent, 1);
        } catch (RuntimeException e) {
            TeaMod.LOG.warn("AeTestSetup: could not create glass cable stack", e);
            return false;
        }
        if (cable == null) {
            TeaMod.LOG.warn("AeTestSetup: glass cable item stack unavailable");
            return false;
        }
        cable.stackSize = 1;
        IPartHost host = (IPartHost) te;
        try {
            ForgeDirection placed = host.addPart(cable, ForgeDirection.UNKNOWN, actor);
            if (placed == null) {
                TeaMod.LOG.warn("AeTestSetup: glass cable could not be added at ({},{},{})", x, y, z);
                return false;
            }
            host.markForUpdate();
            host.markForSave();
            TeaMod.LOG.info("AeTestSetup: added glass cable center at ({},{},{})", x, y, z);
            return true;
        } catch (RuntimeException e) {
            TeaMod.LOG.warn("AeTestSetup: exception adding glass cable at ({},{},{})", x, y, z, e);
            return false;
        }
    }

    private static boolean addStorageBus(World world, int x, int y, int z, ForgeDirection side, EntityPlayer actor) {
        TileEntity te = world.getTileEntity(x, y, z);
        if (!(te instanceof IPartHost)) {
            TeaMod.LOG.warn("AeTestSetup: cable bus host tile entity missing at ({},{},{})", x, y, z);
            return false;
        }
        IItemDefinition busDef = AEApi.instance()
            .definitions()
            .parts()
            .storageBus();
        if (busDef == null) {
            TeaMod.LOG.warn("AeTestSetup: storage bus part definition unavailable");
            return false;
        }
        Optional<ItemStack> busOpt = busDef.maybeStack(1);
        if (!busOpt.isPresent() || busOpt.get() == null) {
            TeaMod.LOG.warn("AeTestSetup: storage bus item stack unavailable");
            return false;
        }
        ItemStack bus = busOpt.get();
        bus.stackSize = 1;
        IPartHost host = (IPartHost) te;
        try {
            ForgeDirection placed = host.addPart(bus, side, actor);
            if (placed == null) {
                TeaMod.LOG.warn("AeTestSetup: storage bus could not be added on {} face at ({},{},{})", side, x, y, z);
                return false;
            }
            host.markForUpdate();
            host.markForSave();
            TeaMod.LOG.info("AeTestSetup: added Storage Bus on {} face of cable bus at ({},{},{})", placed, x, y, z);
            return true;
        } catch (RuntimeException e) {
            TeaMod.LOG.warn("AeTestSetup: exception adding storage bus at ({},{},{})", x, y, z, e);
            return false;
        }
    }

    /**
     * Adds (or idempotently keeps, or cleanly replaces) an AE2 part on the cable bus at {@code (x, y, z)} on the given
     * face. Returns a human-readable result description; throws IllegalArgumentException/IllegalStateException on
     * invalid targets.
     */
    public static String addPart(World world, int x, int y, int z, ForgeDirection side, String partType) {
        if (world == null || world.isRemote) {
            throw new IllegalArgumentException("addpart must run on a server world");
        }
        if (side == null || side == ForgeDirection.UNKNOWN) {
            throw new IllegalArgumentException("Invalid side (expected up|down|north|south|east|west)");
        }
        String type = partType == null ? ""
            : partType.trim()
                .toLowerCase(Locale.ROOT);
        ItemStack partStack;
        String expectedPartClassName;
        switch (type) {
            case "storage_bus":
                partStack = requireAePartStack(
                    AEApi.instance()
                        .definitions()
                        .parts()
                        .storageBus(),
                    type);
                expectedPartClassName = "appeng.parts.misc.PartStorageBus";
                break;
            case "fluid_storage_bus":
                partStack = createAe2fcFluidStorageBusStack();
                expectedPartClassName = AE2FC_FLUID_STORAGE_BUS_PART_CLASS;
                break;
            case "import_bus":
                partStack = requireAePartStack(
                    AEApi.instance()
                        .definitions()
                        .parts()
                        .importBus(),
                    type);
                expectedPartClassName = "appeng.parts.automation.PartImportBus";
                break;
            case "export_bus":
                partStack = requireAePartStack(
                    AEApi.instance()
                        .definitions()
                        .parts()
                        .exportBus(),
                    type);
                expectedPartClassName = "appeng.parts.automation.PartExportBus";
                break;
            case "interface":
                partStack = requireAePartStack(
                    AEApi.instance()
                        .definitions()
                        .parts()
                        .iface(),
                    type);
                expectedPartClassName = "appeng.parts.misc.PartInterface";
                break;
            case "level_emitter":
                partStack = requireAePartStack(
                    AEApi.instance()
                        .definitions()
                        .parts()
                        .levelEmitter(),
                    type);
                expectedPartClassName = "appeng.parts.automation.PartLevelEmitter";
                break;
            case "advanced_level_emitter":
                partStack = requireAePartStack(
                    AEApi.instance()
                        .definitions()
                        .parts()
                        .advancedLevelEmitter(),
                    type);
                expectedPartClassName = "appeng.parts.automation.PartAdvancedLevelEmitter";
                break;
            default:
                throw new IllegalArgumentException(
                    "Unknown part type '" + partType + "' (expected " + PART_TYPES_USAGE + ")");
        }
        TileEntity te = world.getTileEntity(x, y, z);
        if (!(te instanceof IPartHost)) {
            throw new IllegalArgumentException(
                "No cable bus/IPartHost at " + x
                    + ","
                    + y
                    + ","
                    + z
                    + " (found "
                    + (te == null ? "no tile entity"
                        : te.getClass()
                            .getName())
                    + ")");
        }
        IPartHost host = (IPartHost) te;
        String sideName = side.name()
            .toLowerCase(Locale.ROOT);
        IPart existing = host.getPart(side);
        boolean replaced = false;
        if (existing != null) {
            if (existing.getClass()
                .getName()
                .equals(expectedPartClassName)) {
                String msg = "Part " + type
                    + " already present on "
                    + sideName
                    + " face of "
                    + host.getClass()
                        .getSimpleName()
                    + " at "
                    + x
                    + ","
                    + y
                    + ","
                    + z
                    + " ("
                    + existing.getClass()
                        .getSimpleName()
                    + ")";
                TeaMod.LOG.info("AeTestSetup: {}", msg);
                return msg;
            }
            TeaMod.LOG.info(
                "AeTestSetup: removing existing {} part on {} face at ({},{},{}) before adding {}",
                existing.getClass()
                    .getSimpleName(),
                sideName,
                x,
                y,
                z,
                type);
            host.removePart(side, false);
            replaced = true;
        }
        EntityPlayer actor = fakePlayer(world);
        ForgeDirection placed;
        try {
            placed = host.addPart(partStack, side, actor);
        } catch (RuntimeException e) {
            throw new IllegalStateException(
                "Exception adding " + type + " part on " + sideName + " face at " + x + "," + y + "," + z + ": " + e,
                e);
        }
        if (placed == null) {
            boolean canAdd = false;
            try {
                canAdd = host.canAddPart(partStack, side);
            } catch (RuntimeException e) {
                TeaMod.LOG.debug("AeTestSetup: canAddPart diagnostic failed for " + type, e);
            }
            throw new IllegalStateException(
                "Could not add " + type
                    + " part on "
                    + sideName
                    + " face at "
                    + x
                    + ","
                    + y
                    + ","
                    + z
                    + " (canAddPart="
                    + canAdd
                    + ", host="
                    + host.getClass()
                        .getSimpleName()
                    + ")");
        }
        host.markForUpdate();
        host.markForSave();
        IPart added = host.getPart(placed);
        String addedClass = added == null ? "unknown"
            : added.getClass()
                .getName();
        String msg = "Added " + type
            + " part on "
            + placed.name()
                .toLowerCase(Locale.ROOT)
            + " face of "
            + host.getClass()
                .getSimpleName()
            + " at "
            + x
            + ","
            + y
            + ","
            + z
            + " class="
            + addedClass
            + (replaced ? " (replaced existing part)" : "");
        TeaMod.LOG.info("AeTestSetup: {}", msg);
        return msg;
    }

    private static ItemStack requireAePartStack(IItemDefinition def, String label) {
        if (def == null) {
            throw new IllegalStateException("Part definition for '" + label + "' is unavailable");
        }
        Optional<ItemStack> opt = def.maybeStack(1);
        if (!opt.isPresent() || opt.get() == null
            || opt.get()
                .getItem() == null) {
            throw new IllegalStateException("Item stack for part '" + label + "' is unavailable");
        }
        ItemStack stack = opt.get()
            .copy();
        stack.stackSize = 1;
        return stack;
    }

    private static ItemStack createAe2fcFluidStorageBusStack() {
        Item item = findRegisteredItem(AE2FC_FLUID_STORAGE_BUS_ITEMS);
        if (item == null) {
            item = findHolderItem("FLUID_STORAGE_BUS");
        }
        if (item == null) {
            throw new IllegalStateException(
                "AE2FC fluid storage bus is unavailable (no registered item ae2fc:part_fluid_storage_bus / "
                    + AE2FC_HOLDER_CLASS
                    + ".FLUID_STORAGE_BUS; classPresent="
                    + classPresent(AE2FC_FLUID_STORAGE_BUS_ITEM_CLASS)
                    + "; is AE2FC installed?)");
        }
        if (!(item instanceof IPartItem)) {
            throw new IllegalStateException(
                "AE2FC fluid storage bus item " + item
                    + " (class "
                    + item.getClass()
                        .getName()
                    + ") is not an AE2 IPartItem");
        }
        ItemStack stack = new ItemStack(item, 1, 0);
        stack.stackSize = 1;
        return stack;
    }

    /**
     * Inserts an AE2FC basic fluid storage cell into the first empty slot of the ME Drive at {@code (x, y, z)}. AE2FC
     * is accessed reflectively so the mod is an optional runtime dependency.
     */
    public static String addFluidStorageCell(World world, int x, int y, int z, String tierText) {
        if (world == null || world.isRemote) {
            throw new IllegalArgumentException("addfluidcell must run on a server world");
        }
        String tier = normalizeCellTier(tierText);
        String fieldName = "CELL" + tier.toUpperCase(Locale.ROOT);
        Item item = findHolderItem(fieldName);
        if (item == null) {
            String shortTier = tier.substring(0, tier.length() - 1);
            item = findRegisteredItem(
                "ae2fc:fluid_storage" + shortTier,
                "ae2fc:fluid_storage" + shortTier + "k",
                "ae2fc:item.fluid_storage" + shortTier);
        }
        if (item == null) {
            throw new IllegalStateException(
                "AE2FC " + tier
                    + " fluid storage cell is unavailable (no "
                    + AE2FC_HOLDER_CLASS
                    + "."
                    + fieldName
                    + " and no registered ae2fc:fluid_storage item; is AE2FC installed and fluidCells enabled?)");
        }
        ItemStack cell = new ItemStack(item, 1, 0);
        cell.stackSize = 1;
        TileEntity te = world.getTileEntity(x, y, z);
        if (!(te instanceof TileDrive)) {
            throw new IllegalArgumentException(
                "No ME Drive at " + x
                    + ","
                    + y
                    + ","
                    + z
                    + " (found "
                    + (te == null ? "no tile entity"
                        : te.getClass()
                            .getName())
                    + ")");
        }
        TileDrive drive = (TileDrive) te;
        IInventory inv = drive.getInternalInventory();
        if (inv == null) {
            throw new IllegalStateException("ME Drive inventory unavailable at " + x + "," + y + "," + z);
        }
        int slot = -1;
        for (int i = 0; i < inv.getSizeInventory(); i++) {
            if (inv.getStackInSlot(i) == null) {
                slot = i;
                break;
            }
        }
        if (slot < 0) {
            throw new IllegalStateException(
                "ME Drive at " + x + "," + y + "," + z + " has no empty slot for a fluid storage cell");
        }
        inv.setInventorySlotContents(slot, cell);
        te.markDirty();
        String registryName = String.valueOf(Item.itemRegistry.getNameForObject(cell.getItem()));
        String msg = "Inserted AE2FC " + tier
            + " fluid storage cell into ME Drive at "
            + x
            + ","
            + y
            + ","
            + z
            + " slot="
            + slot
            + " item="
            + registryName
            + " meta="
            + cell.getItemDamage()
            + " class="
            + cell.getItem()
                .getClass()
                .getName();
        TeaMod.LOG.info("AeTestSetup: {}", msg);
        return msg;
    }

    private static String normalizeCellTier(String tierText) {
        String tier = tierText == null || tierText.trim()
            .isEmpty() ? "4k"
                : tierText.trim()
                    .toLowerCase(Locale.ROOT);
        switch (tier) {
            case "1k":
            case "4k":
            case "16k":
            case "64k":
            case "256k":
            case "1024k":
            case "4096k":
            case "16384k":
                return tier;
            default:
                throw new IllegalArgumentException(
                    "Invalid fluid cell tier '" + tierText + "' (expected " + FLUID_CELL_TIERS + ")");
        }
    }

    private static Item findRegisteredItem(String... registryNames) {
        if (Item.itemRegistry == null) {
            return null;
        }
        for (String name : registryNames) {
            try {
                Object obj = Item.itemRegistry.getObject(name);
                if (obj instanceof Item) {
                    return (Item) obj;
                }
            } catch (RuntimeException e) {
                TeaMod.LOG.debug("AeTestSetup: failed to resolve item registry name " + name, e);
            }
        }
        return null;
    }

    private static Item findHolderItem(String fieldName) {
        try {
            Class<?> holder = Class.forName(AE2FC_HOLDER_CLASS);
            Object value = holder.getField(fieldName)
                .get(null);
            return value instanceof Item ? (Item) value : null;
        } catch (Exception | LinkageError e) {
            return null;
        }
    }

    private static boolean classPresent(String className) {
        try {
            Class.forName(className, false, AeTestSetup.class.getClassLoader());
            return true;
        } catch (Exception | LinkageError e) {
            return false;
        }
    }
}
