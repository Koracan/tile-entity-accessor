package com.koracan.bea.ae;

import net.minecraft.block.Block;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.init.Blocks;
import net.minecraft.init.Items;
import net.minecraft.inventory.IInventory;
import net.minecraft.item.ItemStack;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.tileentity.TileEntityChest;
import net.minecraft.world.World;
import net.minecraft.world.WorldServer;
import net.minecraftforge.common.util.FakePlayerFactory;
import net.minecraftforge.common.util.ForgeDirection;

import com.google.common.base.Optional;
import com.koracan.bea.BeaMod;

import appeng.api.AEApi;
import appeng.api.definitions.IBlockDefinition;
import appeng.api.definitions.IItemDefinition;
import appeng.api.parts.IPartHost;
import appeng.api.util.AEColor;
import appeng.tile.storage.TileDrive;

/**
 * Best-effort programmatic construction of a minimal powered AE2 network for end-to-end tests.
 * <p>
 * Layout relative to the anchor {@code (x, y, z)}:
 * <ul>
 * <li>{@code (x, y, z)} - ME Controller</li>
 * <li>{@code (x + 1, y, z)} - Creative Energy Cell</li>
 * <li>{@code (x - 1, y, z)} - ME Drive containing a 1k ME storage cell in slot 0</li>
 * <li>{@code (x, y + 1, z)} - Cable Bus block holding a Storage Bus on its UP face</li>
 * <li>{@code (x, y + 2, z)} - Chest with 16 coal, adjacent to the Storage Bus</li>
 * </ul>
 * Requires y in [1, 252] so all offsets stay inside the build height. The grid itself forms on the following server
 * ticks, so callers should wait a tick or two before querying {@code ae.list}/{@code ae.inspect}.
 */
public final class AeTestSetup {

    /** Anchor offsets for the blocks placed by {@link #setup(World, int, int, int)}. */
    public static final int CONTROLLER_DX = 0, CONTROLLER_DY = 0, CONTROLLER_DZ = 0;
    public static final int ENERGY_DX = 1, ENERGY_DY = 0, ENERGY_DZ = 0;
    public static final int DRIVE_DX = -1, DRIVE_DY = 0, DRIVE_DZ = 0;
    public static final int CABLE_DX = 0, CABLE_DY = 1, CABLE_DZ = 0;
    public static final int CHEST_DX = 0, CHEST_DY = 2, CHEST_DZ = 0;

    private AeTestSetup() {}

    /** Builds the minimal AE2 network anchored at {@code (x, y, z)} and logs every placed coordinate. */
    public static void setup(World world, int x, int y, int z) {
        if (world == null) {
            BeaMod.LOG.warn("AeTestSetup.setup: world is null");
            return;
        }
        if (world.isRemote) {
            BeaMod.LOG.warn("AeTestSetup.setup: refusing to run on client world");
            return;
        }
        if (y < 1 || y > 252) {
            BeaMod.LOG.warn("AeTestSetup.setup: y={} out of safe range [1, 252]", y);
            return;
        }

        int controllerX = x + CONTROLLER_DX, controllerY = y + CONTROLLER_DY, controllerZ = z + CONTROLLER_DZ;
        int energyX = x + ENERGY_DX, energyY = y + ENERGY_DY, energyZ = z + ENERGY_DZ;
        int driveX = x + DRIVE_DX, driveY = y + DRIVE_DY, driveZ = z + DRIVE_DZ;
        int cableX = x + CABLE_DX, cableY = y + CABLE_DY, cableZ = z + CABLE_DZ;
        int chestX = x + CHEST_DX, chestY = y + CHEST_DY, chestZ = z + CHEST_DZ;

        // Clear the target footprint first so repeated setup calls do not leave stale parts/tile entities around.
        clear(world, controllerX, controllerY, controllerZ);
        clear(world, energyX, energyY, energyZ);
        clear(world, driveX, driveY, driveZ);
        clear(world, cableX, cableY, cableZ);
        clear(world, chestX, chestY, chestZ);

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

        BeaMod.LOG.info(
            "AeTestSetup: dim={} anchor=({},{},{}) controller@({},{},{})={} energy@({},{},{})={} drive@({},{},{})={} cable@({},{},{})={} chest@({},{},{})={} cell={} cablePart={} storageBus={}",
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
            storageBusOk);
    }

    private static void clear(World world, int x, int y, int z) {
        try {
            if (!world.isAirBlock(x, y, z)) {
                world.setBlockToAir(x, y, z);
            }
        } catch (RuntimeException e) {
            BeaMod.LOG.warn("AeTestSetup: failed to clear ({},{},{})", x, y, z, e);
        }
    }

    private static boolean placeBlock(World world, int x, int y, int z, IBlockDefinition definition, String label) {
        if (definition == null) {
            BeaMod.LOG.warn("AeTestSetup: block definition for {} is unavailable", label);
            return false;
        }
        Optional<Block> blockOpt = definition.maybeBlock();
        if (!blockOpt.isPresent()) {
            BeaMod.LOG.warn("AeTestSetup: block for {} is not enabled/registered", label);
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
                BeaMod.LOG.warn(
                    "AeTestSetup: failed to place {} at ({},{},{}) (block now {})",
                    label,
                    x,
                    y,
                    z,
                    world.getBlock(x, y, z));
            }
            return ok;
        } catch (RuntimeException e) {
            BeaMod.LOG.warn("AeTestSetup: exception placing {} at ({},{},{})", label, x, y, z, e);
            return false;
        }
    }

    private static boolean placeChest(World world, int x, int y, int z) {
        try {
            world.setBlock(x, y, z, Blocks.chest, 0, 3);
            TileEntity te = world.getTileEntity(x, y, z);
            if (!(te instanceof TileEntityChest)) {
                BeaMod.LOG.warn("AeTestSetup: chest tile entity missing at ({},{},{})", x, y, z);
                return false;
            }
            TileEntityChest chest = (TileEntityChest) te;
            chest.setInventorySlotContents(0, new ItemStack(Items.coal, 16, 0));
            chest.markDirty();
            BeaMod.LOG.info("AeTestSetup: placed chest with 16x minecraft:coal at ({},{},{})", x, y, z);
            return true;
        } catch (RuntimeException e) {
            BeaMod.LOG.warn("AeTestSetup: exception placing chest at ({},{},{})", x, y, z, e);
            return false;
        }
    }

    private static boolean insertStorageCell(World world, int x, int y, int z) {
        TileEntity te = world.getTileEntity(x, y, z);
        if (!(te instanceof TileDrive)) {
            BeaMod.LOG.warn("AeTestSetup: ME Drive tile entity missing at ({},{},{})", x, y, z);
            return false;
        }
        IItemDefinition cellDef = AEApi.instance()
            .definitions()
            .items()
            .cell1k();
        if (cellDef == null) {
            BeaMod.LOG.warn("AeTestSetup: 1k storage cell item definition unavailable");
            return false;
        }
        Optional<ItemStack> cellOpt = cellDef.maybeStack(1);
        if (!cellOpt.isPresent() || cellOpt.get() == null) {
            BeaMod.LOG.warn("AeTestSetup: 1k storage cell item stack unavailable");
            return false;
        }
        ItemStack cell = cellOpt.get();
        cell.stackSize = 1;
        IInventory inv = ((TileDrive) te).getInternalInventory();
        if (inv == null) {
            BeaMod.LOG.warn("AeTestSetup: ME Drive inventory unavailable at ({},{},{})", x, y, z);
            return false;
        }
        inv.setInventorySlotContents(0, cell);
        te.markDirty();
        BeaMod.LOG.info("AeTestSetup: inserted 1k ME storage cell into ME Drive slot 0 at ({},{},{})", x, y, z);
        return true;
    }

    private static EntityPlayer fakePlayer(World world) {
        try {
            if (world instanceof WorldServer) {
                return FakePlayerFactory.getMinecraft((WorldServer) world);
            }
        } catch (RuntimeException e) {
            BeaMod.LOG.warn("AeTestSetup: could not obtain fake player for part placement", e);
        }
        return null;
    }

    private static boolean addCenterCable(World world, int x, int y, int z, EntityPlayer actor) {
        TileEntity te = world.getTileEntity(x, y, z);
        if (!(te instanceof IPartHost)) {
            BeaMod.LOG.warn("AeTestSetup: cable bus host tile entity missing at ({},{},{})", x, y, z);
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
            BeaMod.LOG.warn("AeTestSetup: could not create glass cable stack", e);
            return false;
        }
        if (cable == null) {
            BeaMod.LOG.warn("AeTestSetup: glass cable item stack unavailable");
            return false;
        }
        cable.stackSize = 1;
        IPartHost host = (IPartHost) te;
        try {
            ForgeDirection placed = host.addPart(cable, ForgeDirection.UNKNOWN, actor);
            if (placed == null) {
                BeaMod.LOG.warn("AeTestSetup: glass cable could not be added at ({},{},{})", x, y, z);
                return false;
            }
            host.markForUpdate();
            host.markForSave();
            BeaMod.LOG.info("AeTestSetup: added glass cable center at ({},{},{})", x, y, z);
            return true;
        } catch (RuntimeException e) {
            BeaMod.LOG.warn("AeTestSetup: exception adding glass cable at ({},{},{})", x, y, z, e);
            return false;
        }
    }

    private static boolean addStorageBus(World world, int x, int y, int z, ForgeDirection side, EntityPlayer actor) {
        TileEntity te = world.getTileEntity(x, y, z);
        if (!(te instanceof IPartHost)) {
            BeaMod.LOG.warn("AeTestSetup: cable bus host tile entity missing at ({},{},{})", x, y, z);
            return false;
        }
        IItemDefinition busDef = AEApi.instance()
            .definitions()
            .parts()
            .storageBus();
        if (busDef == null) {
            BeaMod.LOG.warn("AeTestSetup: storage bus part definition unavailable");
            return false;
        }
        Optional<ItemStack> busOpt = busDef.maybeStack(1);
        if (!busOpt.isPresent() || busOpt.get() == null) {
            BeaMod.LOG.warn("AeTestSetup: storage bus item stack unavailable");
            return false;
        }
        ItemStack bus = busOpt.get();
        bus.stackSize = 1;
        IPartHost host = (IPartHost) te;
        try {
            ForgeDirection placed = host.addPart(bus, side, actor);
            if (placed == null) {
                BeaMod.LOG.warn("AeTestSetup: storage bus could not be added on {} face at ({},{},{})", side, x, y, z);
                return false;
            }
            host.markForUpdate();
            host.markForSave();
            BeaMod.LOG.info("AeTestSetup: added Storage Bus on {} face of cable bus at ({},{},{})", placed, x, y, z);
            return true;
        } catch (RuntimeException e) {
            BeaMod.LOG.warn("AeTestSetup: exception adding storage bus at ({},{},{})", x, y, z, e);
            return false;
        }
    }
}
