package com.koracan.tea.mc;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

import net.minecraft.command.CommandBase;
import net.minecraft.command.ICommandSender;
import net.minecraft.init.Blocks;
import net.minecraft.inventory.IInventory;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.ChatComponentText;
import net.minecraft.world.World;
import net.minecraft.world.WorldServer;
import net.minecraftforge.common.util.ForgeDirection;
import net.minecraftforge.fluids.Fluid;
import net.minecraftforge.fluids.FluidRegistry;
import net.minecraftforge.fluids.FluidStack;

import com.koracan.tea.TeaMod;
import com.koracan.tea.TeaRuntime;
import com.koracan.tea.TeaSettings;
import com.koracan.tea.chat.ChatMessage;
import com.koracan.tea.model.ContainerAccess;
import com.koracan.tea.model.ItemLookup;
import com.koracan.tea.model.ItemStackData;
import com.koracan.tea.model.PartInfo;
import com.koracan.tea.model.Pos;
import com.koracan.tea.model.SlotAccess;
import com.koracan.tea.rpc.RpcException;

import gregtech.api.GregTechAPI;
import gregtech.api.enums.ItemList;
import gregtech.api.interfaces.metatileentity.IMetaTileEntity;
import gregtech.api.interfaces.tileentity.IGregTechTileEntity;
import gregtech.api.metatileentity.implementations.MTEBasicMachine;
import gregtech.api.metatileentity.implementations.MTEBasicTank;
import gregtech.api.metatileentity.implementations.MTEHatch;
import gregtech.api.metatileentity.implementations.MTEMultiBlockBase;
import gregtech.common.tileentities.machines.multi.MTECokeOven;
import gregtech.common.tileentities.storage.MTEDigitalTankBase;

/**
 * Debug/test world setup command registered under name {@code tea}. Only active when
 * {@link TeaSettings#enableTestCommands} is true.
 *
 * <pre>
 * /tea debug cokeoven &lt;x&gt; &lt;y&gt; &lt;z&gt; &lt;facing&gt;
 * /tea debug chest &lt;x&gt; &lt;y&gt; &lt;z&gt; &lt;item[@meta]&gt; &lt;count&gt;
 * /tea debug fill &lt;x&gt; &lt;y&gt; &lt;z&gt; &lt;item[@meta]&gt; &lt;count&gt;
 * /tea debug tank &lt;x&gt; &lt;y&gt; &lt;z&gt; &lt;fluid&gt; &lt;amount&gt;
 * /tea debug dump &lt;x&gt; &lt;y&gt; &lt;z&gt;
 * /tea debug clear &lt;x&gt; &lt;y&gt; &lt;z&gt;
 * /tea debug finish &lt;x&gt; &lt;y&gt; &lt;z&gt;
 * /tea debug chat &lt;playerName&gt; &lt;text...&gt;
 * </pre>
 * 
 * Item arguments accept an optional {@code @meta} suffix (for example {@code minecraft:wool@14}).
 */
public class TeaDebugCommand extends CommandBase {

    private final TeaSettings settings;
    private final TeaRuntime runtime;
    private final DebugChunkLoader chunkLoader;

    public TeaDebugCommand(TeaSettings settings, TeaRuntime runtime, DebugChunkLoader chunkLoader) {
        this.settings = settings == null ? TeaSettings.defaults() : settings;
        this.runtime = runtime;
        this.chunkLoader = chunkLoader;
    }

    @Override
    public String getCommandName() {
        return "tea";
    }

    @Override
    public String getCommandUsage(ICommandSender sender) {
        return "/tea debug cokeoven <x> <y> <z> <north|south|east|west> | "
            + "/tea debug chest <x> <y> <z> <item[@meta]> <count> | "
            + "/tea debug fill <x> <y> <z> <item[@meta]> <count> | "
            + "/tea debug tank <x> <y> <z> <fluid> <amount> | "
            + "/tea debug dump <x> <y> <z> | "
            + "/tea debug clear <x> <y> <z> | "
            + "/tea debug finish <x> <y> <z> | "
            + "/tea debug chat <playerName> <text...>";
    }

    @Override
    public List<String> getCommandAliases() {
        return Collections.emptyList();
    }

    @Override
    public boolean canCommandSenderUseCommand(ICommandSender sender) {
        // Personal-server test helper: gate solely on the config flag; when disabled the command is inactive.
        return settings.enableTestCommands;
    }

    @Override
    public List<String> addTabCompletionOptions(ICommandSender sender, String[] args) {
        if (args.length == 1) {
            return Arrays.asList("debug");
        }
        if (args.length == 2 && "debug".equalsIgnoreCase(args[0])) {
            return Arrays.asList("cokeoven", "chest", "fill", "tank", "dump", "clear", "finish", "chat");
        }
        if (args.length == 6 && "debug".equalsIgnoreCase(args[0]) && "cokeoven".equalsIgnoreCase(args[1])) {
            return Arrays.asList("north", "south", "east", "west");
        }
        return null;
    }

    @Override
    public boolean isUsernameIndex(String[] args, int index) {
        return false;
    }

    @Override
    public void processCommand(ICommandSender sender, String[] args) {
        if (!settings.enableTestCommands) {
            sendError(sender, "Debug commands are disabled (set enableTestCommands=true in tea.cfg)");
            return;
        }
        if (args == null || args.length < 2 || !"debug".equalsIgnoreCase(args[0])) {
            sendError(sender, getCommandUsage(sender));
            return;
        }
        String sub = args[1].toLowerCase(Locale.ROOT);
        try {
            if ("cokeoven".equals(sub)) {
                commandCokeOven(sender, args);
            } else if ("chest".equals(sub)) {
                commandChest(sender, args);
            } else if ("fill".equals(sub)) {
                commandFill(sender, args);
            } else if ("tank".equals(sub)) {
                commandTank(sender, args);
            } else if ("dump".equals(sub)) {
                commandDump(sender, args);
            } else if ("clear".equals(sub)) {
                commandClear(sender, args);
            } else if ("finish".equals(sub)) {
                commandFinish(sender, args);
            } else if ("chat".equals(sub)) {
                commandChat(sender, args);
            } else {
                sendError(sender, "Unknown subcommand '" + args[1] + "'. Usage: " + getCommandUsage(sender));
            }
        } catch (IllegalArgumentException e) {
            sendError(sender, e.getMessage());
        } catch (IllegalStateException e) {
            sendError(sender, e.getMessage());
        } catch (RuntimeException e) {
            TeaMod.LOG.error("tea debug command failed: /" + String.join(" ", args), e);
            sendError(
                sender,
                "Command failed: " + e.getClass()
                    .getSimpleName() + ": " + e.getMessage());
        } finally {
            if ("cokeoven".equals(sub) || "chest".equals(sub)
                || "fill".equals(sub)
                || "tank".equals(sub)
                || "clear".equals(sub)) {
                if (runtime != null && runtime.gateway() != null) runtime.gateway()
                    .invalidate();
            }
        }
    }

    // ---------------------------------------------------------------------
    // debug cokeoven
    // ---------------------------------------------------------------------

    private void commandCokeOven(ICommandSender sender, String[] args) {
        if (args.length != 6) {
            throw new IllegalArgumentException("Usage: /tea debug cokeoven <x> <y> <z> <north|south|east|west>");
        }
        World world = requireServerWorld(sender);
        int x = parseInt(args[2], "x");
        int y = parseInt(args[3], "y");
        int z = parseInt(args[4], "z");
        CokeOvenStructure.Facing facing = CokeOvenStructure.Facing.parse(args[5]);
        if (y <= 0 || y >= 255) {
            throw new IllegalArgumentException("y must be between 1 and 254 for a 3x3x3 structure (got " + y + ")");
        }
        if (GregTechAPI.sBlockCasings12 == null || GregTechAPI.sBlockMachines == null) {
            throw new IllegalStateException("GregTech blocks are not initialized (is GregTech loaded?)");
        }
        CokeOvenStructure.Layout layout = CokeOvenStructure.layout(x, y, z, facing);
        ensureChunksLoaded(world, x - 3, z - 3, x + 3, z + 3);
        for (CokeOvenStructure.Coord brick : layout.bricks) {
            world.setBlock(brick.x, brick.y, brick.z, GregTechAPI.sBlockCasings12, 0, 3);
        }
        if (!world.isAirBlock(layout.air.x, layout.air.y, layout.air.z)) {
            world.setBlockToAir(layout.air.x, layout.air.y, layout.air.z);
        }
        ForgeDirection gtFacing = toForgeDirection(facing);
        ItemStack hatchStack = ItemList.CokeOvenHatch.get(1);
        placeMetaTile(world, layout.hatch.x, layout.hatch.y, layout.hatch.z, hatchStack, gtFacing, "coke oven hatch");
        ItemStack controllerStack = ItemList.CokeOvenController.get(1);
        placeMetaTile(
            world,
            layout.controller.x,
            layout.controller.y,
            layout.controller.z,
            controllerStack,
            gtFacing,
            "coke oven controller");

        TileEntity controllerTe = world.getTileEntity(layout.controller.x, layout.controller.y, layout.controller.z);
        if (!(controllerTe instanceof IGregTechTileEntity)) {
            throw new IllegalStateException(
                "Coke oven controller tile entity missing at " + layout.controller
                    + " (found "
                    + (controllerTe == null ? "null"
                        : controllerTe.getClass()
                            .getName())
                    + ")");
        }
        IGregTechTileEntity controllerGt = (IGregTechTileEntity) controllerTe;
        IMetaTileEntity mte = controllerGt.getMetaTileEntity();
        if (!(mte instanceof MTECokeOven)) {
            throw new IllegalStateException(
                "Controller at " + layout.controller
                    + " is "
                    + (mte == null ? "null"
                        : mte.getClass()
                            .getName())
                    + ", expected MTECokeOven");
        }
        MTECokeOven coke = (MTECokeOven) mte;
        boolean formed = coke.checkStructure(true, controllerGt);
        if (!formed) {
            String msg = "Coke oven structure check FAILED at controller " + layout.controller
                + " facing "
                + facing.name()
                    .toLowerCase(Locale.ROOT)
                + ", hatch "
                + layout.hatch
                + ", errorDisplayID="
                + coke.getErrorDisplayID();
            TeaMod.LOG.warn(msg);
            sendError(sender, msg);
            return;
        }
        String msg = "Coke oven built and formed: controller=" + layout.controller
            + " hatch="
            + layout.hatch
            + " facing="
            + facing.name()
                .toLowerCase(Locale.ROOT)
            + " bricks="
            + layout.bricks.size();
        TeaMod.LOG.info(msg);
        sendInfo(sender, msg);
    }

    /** Shared helper for debug/test commands that place a top-level GregTech meta tile entity programmatically. */
    public static IGregTechTileEntity placeMetaTile(World world, int x, int y, int z, ItemStack stack,
        ForgeDirection facing, String what) {
        if (stack == null || stack.getItem() == null) {
            throw new IllegalStateException(what + ": item stack unavailable (is GregTech initialized?)");
        }
        short metaId = (short) stack.getItemDamage();
        if (metaId <= 0 || metaId >= GregTechAPI.METATILEENTITIES.length
            || GregTechAPI.METATILEENTITIES[metaId] == null) {
            throw new IllegalStateException(
                what + ": no MetaTileEntity registered for item damage " + metaId + " (" + stack.getItem() + ")");
        }
        IMetaTileEntity proto = GregTechAPI.METATILEENTITIES[metaId];
        int blockMeta = proto.getTileEntityBaseType();
        // Replace any existing block/tile entity so repeated setup runs are idempotent (world.setBlock returns false
        // when the block and meta are already identical).
        if (!world.isAirBlock(x, y, z)) {
            clearBlock(world, x, y, z);
        }
        if (!world.setBlock(x, y, z, GregTechAPI.sBlockMachines, blockMeta, 3)) {
            throw new IllegalStateException(what + ": world.setBlock failed at " + x + "," + y + "," + z);
        }
        TileEntity te = world.getTileEntity(x, y, z);
        if (!(te instanceof IGregTechTileEntity)) {
            throw new IllegalStateException(
                what + ": tile entity at "
                    + x
                    + ","
                    + y
                    + ","
                    + z
                    + " is "
                    + (te == null ? "null"
                        : te.getClass()
                            .getName())
                    + " (expected IGregTechTileEntity)");
        }
        IGregTechTileEntity gt = (IGregTechTileEntity) te;
        gt.setInitialValuesAsNBT(null, metaId);
        if (gt.getMetaTileEntity() == null) {
            throw new IllegalStateException(
                what + ": failed to instantiate MetaTileEntity id " + metaId + " at " + x + "," + y + "," + z);
        }
        if (facing != null) gt.setFrontFacing(facing);
        gt.setOwnerName("tea");
        try {
            gt.getMetaTileEntity()
                .initDefaultModes(null);
        } catch (RuntimeException e) {
            TeaMod.LOG.debug("debug setup: failed to initialize default MTE modes", e);
        }
        world.markBlockForUpdate(x, y, z);
        return gt;
    }

    private static ForgeDirection toForgeDirection(CokeOvenStructure.Facing facing) {
        switch (facing) {
            case NORTH:
                return ForgeDirection.NORTH;
            case SOUTH:
                return ForgeDirection.SOUTH;
            case EAST:
                return ForgeDirection.EAST;
            case WEST:
                return ForgeDirection.WEST;
            default:
                throw new IllegalArgumentException("Unsupported facing: " + facing);
        }
    }

    // ---------------------------------------------------------------------
    // debug chest / fill
    // ---------------------------------------------------------------------

    private void commandChest(ICommandSender sender, String[] args) {
        if (args.length != 7) {
            throw new IllegalArgumentException("Usage: /tea debug chest <x> <y> <z> <item[@meta]> <count>");
        }
        World world = requireServerWorld(sender);
        int x = parseInt(args[2], "x");
        int y = parseInt(args[3], "y");
        int z = parseInt(args[4], "z");
        String itemName = args[5];
        int count = parseInt(args[6], "count");
        if (count <= 0) throw new IllegalArgumentException("count must be > 0 (got " + count + ")");
        ensureChunksLoaded(world, x, z, x, z);
        if (!world.isAirBlock(x, y, z)) {
            throw new IllegalArgumentException(
                "Position " + x + "," + y + "," + z + " is not air (found " + world.getBlock(x, y, z) + ")");
        }
        ItemStack proto = resolveItem(itemName, count);
        if (!world.setBlock(x, y, z, Blocks.chest, 0, 3)) {
            throw new IllegalStateException("Failed to place chest at " + x + "," + y + "," + z);
        }
        TileEntity te = world.getTileEntity(x, y, z);
        if (!(te instanceof IInventory)) {
            throw new IllegalStateException(
                "Chest placed at " + x
                    + ","
                    + y
                    + ","
                    + z
                    + " but tile entity is "
                    + (te == null ? "null"
                        : te.getClass()
                            .getName())
                    + " [diag block="
                    + world.getBlock(x, y, z)
                    + " meta="
                    + world.getBlockMetadata(x, y, z)
                    + " hasTE="
                    + world.getBlock(x, y, z)
                        .hasTileEntity(world.getBlockMetadata(x, y, z))
                    + " chunkLoaded="
                    + world.getChunkFromChunkCoords(x >> 4, z >> 4).isChunkLoaded
                    + " dim="
                    + world.provider.dimensionId
                    + " isRemote="
                    + world.isRemote
                    + "]");
        }
        IInventory inv = (IInventory) te;
        int inserted = insertItems(inv, proto, count);
        if (inserted <= 0) {
            throw new IllegalStateException(
                "Placed chest at " + x + "," + y + "," + z + " but inserted 0/" + count + " items of " + itemName);
        }
        String msg = "Placed chest at " + x
            + ","
            + y
            + ","
            + z
            + " with "
            + inserted
            + "/"
            + count
            + " x "
            + itemName
            + (inserted < count ? " (container full; " + (count - inserted) + " did not fit)" : "");
        TeaMod.LOG.info(msg);
        sendInfo(sender, msg);
    }

    private void commandFill(ICommandSender sender, String[] args) {
        if (args.length != 7) {
            throw new IllegalArgumentException("Usage: /tea debug fill <x> <y> <z> <item[@meta]> <count>");
        }
        World world = requireServerWorld(sender);
        int x = parseInt(args[2], "x");
        int y = parseInt(args[3], "y");
        int z = parseInt(args[4], "z");
        String itemName = args[5];
        int count = parseInt(args[6], "count");
        if (count <= 0) throw new IllegalArgumentException("count must be > 0 (got " + count + ")");
        ensureChunksLoaded(world, x, z, x, z);
        TileEntity te = world.getTileEntity(x, y, z);
        if (!(te instanceof IInventory)) {
            throw new IllegalArgumentException(
                "No container/machine inventory at " + x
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
        IInventory inv = (IInventory) te;
        ItemStack proto = resolveItem(itemName, count);
        int inserted = insertItems(inv, proto, count);
        if (inserted <= 0) {
            throw new IllegalStateException(
                "Inserted 0/" + count
                    + " x "
                    + itemName
                    + " into "
                    + x
                    + ","
                    + y
                    + ","
                    + z
                    + " (container full or slot incompatible)");
        }
        String msg = "Inserted " + inserted
            + "/"
            + count
            + " x "
            + itemName
            + " into "
            + x
            + ","
            + y
            + ","
            + z
            + (inserted < count ? " (container full; " + (count - inserted) + " did not fit)" : "");
        TeaMod.LOG.info(msg);
        sendInfo(sender, msg);
    }

    // ---------------------------------------------------------------------
    // debug tank
    // ---------------------------------------------------------------------

    /**
     * Places a GregTech Super Tank (LV, 4,000,000 mB) at x/y/z and fills it with the requested Forge fluid amount.
     * Example: {@code /tea debug tank 100 64 100 water 1000}.
     */
    private void commandTank(ICommandSender sender, String[] args) {
        if (args.length != 7) {
            throw new IllegalArgumentException("Usage: /tea debug tank <x> <y> <z> <fluid> <amount>");
        }
        World world = requireServerWorld(sender);
        int x = parseInt(args[2], "x");
        int y = parseInt(args[3], "y");
        int z = parseInt(args[4], "z");
        if (y < 0 || y > 255) {
            throw new IllegalArgumentException("y must be between 0 and 255 (got " + y + ")");
        }
        String fluidName = args[5];
        int amount = parseInt(args[6], "amount");
        if (amount <= 0) {
            throw new IllegalArgumentException("amount must be > 0 mB (got " + amount + ")");
        }
        Fluid fluid = FluidRegistry.getFluid(fluidName);
        if (fluid == null) {
            fluid = FluidRegistry.getFluid(fluidName.toLowerCase(Locale.ROOT));
        }
        if (fluid == null) {
            throw new IllegalArgumentException(
                "Unknown fluid '" + fluidName + "' (use Forge fluid names like water, lava or steam)");
        }
        ensureChunksLoaded(world, x, z, x, z);
        ItemStack tankStack;
        try {
            tankStack = ItemList.Super_Tank_LV.get(1);
        } catch (RuntimeException e) {
            throw new IllegalStateException("Could not create Super_Tank_LV item stack: " + e, e);
        }
        if (tankStack == null || tankStack.getItem() == null) {
            throw new IllegalStateException("Super_Tank_LV item stack is unavailable (is GregTech initialized?)");
        }
        IGregTechTileEntity gt = placeMetaTile(world, x, y, z, tankStack, ForgeDirection.SOUTH, "fluid tank");
        IMetaTileEntity mte = gt.getMetaTileEntity();
        if (!(mte instanceof MTEBasicTank)) {
            throw new IllegalStateException(
                "Placed tank at " + x
                    + ","
                    + y
                    + ","
                    + z
                    + " is "
                    + (mte == null ? "null"
                        : mte.getClass()
                            .getName())
                    + " (expected MTEBasicTank)");
        }
        MTEBasicTank tank = (MTEBasicTank) mte;
        if (tank instanceof MTEDigitalTankBase) {
            // Let AE storage buses / fluid ports fill the tank from any face (including its front/output face).
            MTEDigitalTankBase digitalTank = (MTEDigitalTankBase) tank;
            digitalTank.setAllowInputFromOutputSide(true);
            digitalTank.setOutputFluid(false);
        }
        int capacity = tank.getRealCapacity();
        int filled = tank.fill(new FluidStack(fluid, amount), true);
        if (filled <= 0) {
            throw new IllegalStateException(
                "Tank at " + x
                    + ","
                    + y
                    + ","
                    + z
                    + " accepted 0/"
                    + amount
                    + " mB of "
                    + fluid.getName()
                    + " (capacity "
                    + capacity
                    + ")");
        }
        tank.markDirty();
        world.markBlockForUpdate(x, y, z);
        FluidStack stored = tank.getDrainableStack();
        String storedText = stored == null ? "empty"
            : stored.getFluid()
                .getName() + ":"
                + stored.amount
                + "mB";
        String msg = "Placed fluid tank at " + x
            + ","
            + y
            + ","
            + z
            + ": item=Super_Tank_LV class="
            + mte.getClass()
                .getName()
            + " capacity="
            + capacity
            + " requested="
            + fluid.getName()
                .toLowerCase(Locale.ROOT)
            + ":"
            + amount
            + "mB filled="
            + filled
            + "mB stored="
            + storedText
            + (filled < amount ? " (capacity limited)" : "");
        TeaMod.LOG.info(msg);
        sendInfo(sender, msg);
    }

    private ItemStack resolveItem(String itemSpec, int count) {
        ItemSpec spec = parseItemSpec(itemSpec);
        Object obj;
        try {
            obj = Item.itemRegistry.getObject(spec.registryName);
        } catch (RuntimeException e) {
            obj = null;
        }
        if (!(obj instanceof Item)) {
            throw new IllegalArgumentException(
                "Unknown item '" + spec.registryName
                    + "' (use registry names like minecraft:coal or minecraft:wool@14)");
        }
        return new ItemStack((Item) obj, count, spec.meta);
    }

    /** Parses {@code registryName} or {@code registryName@meta} into its two parts (pure helper for tests). */
    static ItemSpec parseItemSpec(String itemSpec) {
        if (itemSpec == null) {
            throw new IllegalArgumentException("Item name must not be null (use <item[@meta]>)");
        }
        String spec = itemSpec.trim();
        if (spec.isEmpty()) {
            throw new IllegalArgumentException("Item name must not be empty (use <item[@meta]>)");
        }
        int at = spec.lastIndexOf('@');
        if (at < 0) {
            return new ItemSpec(spec, 0);
        }
        String registryName = spec.substring(0, at)
            .trim();
        String metaText = spec.substring(at + 1)
            .trim();
        if (registryName.isEmpty() || metaText.isEmpty()) {
            throw new IllegalArgumentException(
                "Invalid item '" + itemSpec
                    + "': expected <registry name>[@<meta>], e.g. minecraft:coal or minecraft:wool@14");
        }
        int meta;
        try {
            meta = Integer.parseInt(metaText);
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException(
                "Invalid metadata '" + metaText + "' in item '" + itemSpec + "' (expected a non-negative integer)");
        }
        if (meta < 0 || meta > Short.MAX_VALUE) {
            throw new IllegalArgumentException(
                "Metadata " + meta + " in item '" + itemSpec + "' out of range [0, " + Short.MAX_VALUE + "]");
        }
        return new ItemSpec(registryName, meta);
    }

    static final class ItemSpec {

        final String registryName;
        final int meta;

        ItemSpec(String registryName, int meta) {
            this.registryName = registryName;
            this.meta = meta;
        }
    }

    private static int insertItems(IInventory inv, ItemStack proto, int count) {
        if (proto == null || count <= 0) return 0;
        int remaining = count;
        int invLimit = inv.getInventoryStackLimit() > 0 ? inv.getInventoryStackLimit() : 64;
        int perSlot = Math.max(1, Math.min(64, Math.min(invLimit, proto.getMaxStackSize())));
        int size = inv.getSizeInventory();
        for (int i = 0; i < size && remaining > 0; i++) {
            ItemStack current = inv.getStackInSlot(i);
            if (current == null) {
                int n = Math.min(remaining, perSlot);
                ItemStack put = proto.copy();
                put.stackSize = n;
                inv.setInventorySlotContents(i, put);
                remaining -= n;
            } else {
                if (!current.isItemEqual(proto)) continue;
                if (!ItemStack.areItemStackTagsEqual(current, proto)) continue;
                int slotMax = Math.max(1, Math.min(64, Math.min(invLimit, current.getMaxStackSize())));
                int space = slotMax - current.stackSize;
                if (space <= 0) continue;
                int n = Math.min(remaining, space);
                ItemStack put = current.copy();
                put.stackSize = current.stackSize + n;
                inv.setInventorySlotContents(i, put);
                remaining -= n;
            }
        }
        if (remaining != count) inv.markDirty();
        return count - remaining;
    }

    // ---------------------------------------------------------------------
    // debug dump
    // ---------------------------------------------------------------------

    private void commandDump(ICommandSender sender, String[] args) {
        if (args.length != 5) {
            throw new IllegalArgumentException("Usage: /tea debug dump <x> <y> <z>");
        }
        World world = requireServerWorld(sender);
        int x = parseInt(args[2], "x");
        int y = parseInt(args[3], "y");
        int z = parseInt(args[4], "z");
        ensureChunksLoaded(world, x, z, x, z);
        TileEntity te = world.getTileEntity(x, y, z);
        if (te == null) {
            throw new IllegalArgumentException("No tile entity at " + x + "," + y + "," + z);
        }
        Pos pos = new Pos(world.provider.dimensionId, x, y, z);
        StringBuilder sb = new StringBuilder();
        sb.append("dump ")
            .append(pos)
            .append(" block=")
            .append(world.getBlock(x, y, z))
            .append(" meta=")
            .append(world.getBlockMetadata(x, y, z))
            .append(" te=")
            .append(
                te.getClass()
                    .getName());

        ContainerAccess access = null;
        if (te instanceof IGregTechTileEntity) {
            IGregTechTileEntity gt = (IGregTechTileEntity) te;
            IMetaTileEntity mte = gt.getMetaTileEntity();
            if (mte != null) {
                String handle = mte instanceof MTEHatch ? McHandleRegistry.containerHandle(pos)
                    : McHandleRegistry.machineHandle(pos);
                access = McAccessBuilder.buildOpenAccess(handle, pos, te);
            }
        } else if (te instanceof IInventory) {
            access = McAccessBuilder.buildOpenAccess(McHandleRegistry.containerHandle(pos), pos, te);
        }
        if (access != null) {
            sb.append("\n  handle=")
                .append(access.handle())
                .append(" kind=")
                .append(access.kind())
                .append(" name=")
                .append(access.name());
            sb.append("\n  parts:");
            for (PartInfo part : access.parts()) {
                sb.append("\n    - ")
                    .append(part.kind)
                    .append(" '")
                    .append(part.name)
                    .append("' ")
                    .append(part.handle);
            }
            if (access.machine() != null) {
                sb.append("\n  machine=")
                    .append(
                        access.machine()
                            .toJson());
            }
            if (!access.recipeMapIds()
                .isEmpty()) {
                sb.append("\n  recipeMaps=")
                    .append(access.recipeMapIds());
            }
            sb.append("\n  slots=")
                .append(
                    access.slots()
                        .size());
            for (SlotAccess slot : access.slots()) {
                sb.append("\n    [")
                    .append(slot.ownerHandle())
                    .append("#")
                    .append(slot.index())
                    .append("] ")
                    .append(slot.role())
                    .append(" '")
                    .append(slot.label())
                    .append("' cap=")
                    .append(slot.capacity());
                ItemStackData item = slot.get();
                if (item != null) {
                    sb.append(" -> ")
                        .append(item.count)
                        .append("x ")
                        .append(ItemLookup.formatItem(item.item, item.meta));
                    if (!item.display.isEmpty()) sb.append(" (")
                        .append(item.display)
                        .append(")");
                    if (!item.nbtDigest.isEmpty()) sb.append(" nbt=")
                        .append(item.nbtDigest);
                }
            }
        } else {
            sb.append(" (no supported container/machine view)");
            if (te instanceof IInventory) {
                IInventory inv = (IInventory) te;
                sb.append("\n  raw inventory size=")
                    .append(inv.getSizeInventory());
                for (int i = 0; i < inv.getSizeInventory(); i++) {
                    ItemStack stack = inv.getStackInSlot(i);
                    if (stack == null) continue;
                    ItemStackData data = McItemCodec.toData(stack);
                    sb.append("\n    slot ")
                        .append(i)
                        .append(": ")
                        .append(data != null ? data.toString() : String.valueOf(stack));
                }
            }
            if (te instanceof IGregTechTileEntity) {
                IGregTechTileEntity gt = (IGregTechTileEntity) te;
                IMetaTileEntity mte = gt.getMetaTileEntity();
                if (mte instanceof MTEMultiBlockBase) {
                    MTEMultiBlockBase mb = (MTEMultiBlockBase) mte;
                    sb.append("\n  multiblock formed=")
                        .append(mb.mMachine)
                        .append(" errorDisplayID=")
                        .append(mb.getErrorDisplayID())
                        .append(" progress=")
                        .append(mb.mProgresstime)
                        .append("/")
                        .append(mb.mMaxProgresstime)
                        .append(" inputBusses=")
                        .append(mb.mInputBusses == null ? 0 : mb.mInputBusses.size())
                        .append(" outputBusses=")
                        .append(mb.mOutputBusses == null ? 0 : mb.mOutputBusses.size());
                } else if (mte instanceof MTEBasicMachine) {
                    MTEBasicMachine bm = (MTEBasicMachine) mte;
                    sb.append("\n  basicMachine inputSlots=")
                        .append(bm.mInputSlotCount)
                        .append(" outputSlots=")
                        .append(bm.mOutputItems.length);
                }
            }
        }
        String msg = sb.toString();
        TeaMod.LOG.info(msg);
        sendInfo(sender, msg);
    }

    // ---------------------------------------------------------------------
    // Helpers
    // ---------------------------------------------------------------------

    private void commandChat(ICommandSender sender, String[] args) {
        if (args.length < 4) {
            throw new IllegalArgumentException("Usage: /tea debug chat <playerName> <text...>");
        }
        String playerName = args[2];
        if (playerName.trim()
            .isEmpty()) {
            throw new IllegalArgumentException("playerName must not be empty");
        }
        StringBuilder text = new StringBuilder();
        for (int i = 3; i < args.length; i++) {
            if (text.length() > 0) text.append(' ');
            text.append(args[i]);
        }
        if (runtime == null || runtime.chatService() == null) {
            throw new IllegalStateException("Server runtime is not running");
        }
        try {
            ChatMessage message = runtime.chatService()
                .enqueueTest(playerName, text.toString());
            sendInfo(sender, "Queued chat message " + message.id + " from " + message.playerName);
        } catch (RpcException e) {
            sendError(sender, e.getMessage());
        }
    }

    private void commandClear(ICommandSender sender, String[] args) {
        if (args.length != 5) {
            throw new IllegalArgumentException("Usage: /tea debug clear <x> <y> <z>");
        }
        World world = requireServerWorld(sender);
        int x = parseInt(args[2], "x");
        int y = parseInt(args[3], "y");
        int z = parseInt(args[4], "z");
        if (y < 0 || y > 255) {
            throw new IllegalArgumentException("y must be between 0 and 255 (got " + y + ")");
        }
        ensureChunksLoaded(world, x, z, x, z);
        clearBlock(world, x, y, z);
        sendInfo(sender, "Cleared block at " + x + "," + y + "," + z);
    }

    /** Clears a block/tile entity even if a modded machine removal hook throws (common for debug-owned machines). */
    private static void clearBlock(World world, int x, int y, int z) {
        try {
            if (!world.isAirBlock(x, y, z)) world.setBlockToAir(x, y, z);
        } catch (RuntimeException e) {
            TeaMod.LOG.warn("tea debug: block removal hook failed at {},{},{}: {}", x, y, z, e.toString());
        }
        try {
            world.removeTileEntity(x, y, z);
        } catch (RuntimeException e) {
            TeaMod.LOG.warn("tea debug: tile entity removal hook failed at {},{},{}: {}", x, y, z, e.toString());
        }
    }

    /** Test helper: moves a running GT multiblock to its last progress tick so it completes on the next tick. */
    private void commandFinish(ICommandSender sender, String[] args) {
        if (args.length != 5) {
            throw new IllegalArgumentException("Usage: /tea debug finish <x> <y> <z>");
        }
        World world = requireServerWorld(sender);
        int x = parseInt(args[2], "x");
        int y = parseInt(args[3], "y");
        int z = parseInt(args[4], "z");
        ensureChunksLoaded(world, x, z, x, z);
        TileEntity te = world.getTileEntity(x, y, z);
        if (!(te instanceof IGregTechTileEntity)) {
            throw new IllegalArgumentException("No GT machine at " + x + "," + y + "," + z);
        }
        IMetaTileEntity mte = ((IGregTechTileEntity) te).getMetaTileEntity();
        if (!(mte instanceof MTEMultiBlockBase)) {
            throw new IllegalArgumentException("Machine at " + x + "," + y + "," + z + " is not a GT multiblock");
        }
        MTEMultiBlockBase mb = (MTEMultiBlockBase) mte;
        if (!mb.mMachine) {
            throw new IllegalStateException("Multiblock at " + x + "," + y + "," + z + " is not formed");
        }
        if (mb.mMaxProgresstime <= 0 || mb.mProgresstime >= mb.mMaxProgresstime) {
            throw new IllegalStateException(
                "Machine at " + x
                    + ","
                    + y
                    + ","
                    + z
                    + " is not running (progress "
                    + mb.mProgresstime
                    + "/"
                    + mb.mMaxProgresstime
                    + ")");
        }
        int old = mb.mProgresstime;
        mb.mProgresstime = mb.mMaxProgresstime - 1;
        sendInfo(
            sender,
            "Advanced machine at " + x
                + ","
                + y
                + ","
                + z
                + " from "
                + old
                + "/"
                + mb.mMaxProgresstime
                + " to "
                + mb.mProgresstime
                + "/"
                + mb.mMaxProgresstime);
    }

    private static World requireServerWorld(ICommandSender sender) {
        World world = sender == null ? null : sender.getEntityWorld();
        if (world == null || world.isRemote) {
            throw new IllegalArgumentException("Command sender has no server world");
        }
        return world;
    }

    /**
     * Debug setups run on a server with no players, where chunks are not loaded on demand. Force-load the chunks
     * covering the given block area before touching blocks. Chunks near spawn stay loaded afterwards.
     */
    private void ensureChunksLoaded(World world, int minX, int minZ, int maxX, int maxZ) {
        if (!(world instanceof WorldServer)) {
            return;
        }
        if (chunkLoader != null) {
            chunkLoader.forceArea(world, minX, minZ, maxX, maxZ);
        }
        WorldServer ws = (WorldServer) world;
        for (int cx = minX >> 4; cx <= maxX >> 4; cx++) {
            for (int cz = minZ >> 4; cz <= maxZ >> 4; cz++) {
                if (!ws.getChunkProvider()
                    .chunkExists(cx, cz)) {
                    ws.getChunkProvider()
                        .loadChunk(cx, cz);
                }
            }
        }
    }

    private static int parseInt(String text, String name) {
        try {
            return Integer.parseInt(text);
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException("Invalid " + name + " '" + text + "' (expected integer)");
        }
    }

    private static void sendInfo(ICommandSender sender, String message) {
        if (sender != null) sender.addChatMessage(new ChatComponentText("[tea] " + message));
    }

    private static void sendError(ICommandSender sender, String message) {
        if (sender != null) sender.addChatMessage(new ChatComponentText("[tea] ERROR: " + message));
    }
}
