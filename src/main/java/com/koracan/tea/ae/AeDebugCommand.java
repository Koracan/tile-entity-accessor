package com.koracan.tea.ae;

import java.util.List;
import java.util.Locale;

import net.minecraft.command.CommandBase;
import net.minecraft.command.ICommandSender;
import net.minecraft.util.ChatComponentText;
import net.minecraft.util.EnumChatFormatting;
import net.minecraft.world.World;
import net.minecraftforge.common.util.ForgeDirection;

import com.koracan.tea.TeaMod;
import com.koracan.tea.TeaRuntime;
import com.koracan.tea.TeaSettings;
import com.koracan.tea.mc.DebugChunkLoader;

/**
 * Debug command {@code /teadebug setup <x> <y> <z>} (builds the AE2 test network via {@link AeTestSetup}) and
 * {@code /teadebug addpart <x> <y> <z> <side> <part>} (adds/replaces an AE2/AE2FC part on a cable bus), plus
 * {@code /teadebug addfluidcell <x> <y> <z> [tier]} (inserts an AE2FC fluid storage cell into an ME Drive). Inactive
 * unless {@link TeaSettings#enableTestCommands} is true.
 */
public final class AeDebugCommand extends CommandBase {

    public static final String NAME = "teadebug";

    private final TeaSettings settings;
    private final TeaRuntime runtime;
    private final DebugChunkLoader chunkLoader;

    public AeDebugCommand(TeaSettings settings, TeaRuntime runtime, DebugChunkLoader chunkLoader) {
        this.settings = settings == null ? TeaSettings.defaults() : settings;
        this.runtime = runtime;
        this.chunkLoader = chunkLoader;
    }

    private static final String[] SIDES = { "up", "down", "north", "south", "east", "west" };
    private static final String[] PART_TYPES = { "storage_bus", "fluid_storage_bus", "import_bus", "export_bus",
        "interface", "level_emitter", "advanced_level_emitter" };
    private static final String[] FLUID_CELL_TIERS = { "1k", "4k", "16k", "64k", "256k", "1024k", "4096k", "16384k" };

    @Override
    public String getCommandName() {
        return NAME;
    }

    @Override
    public String getCommandUsage(ICommandSender sender) {
        return "/" + NAME
            + " setup <x> <y> <z> | /"
            + NAME
            + " addpart <x> <y> <z> <up|down|north|south|east|west> <"
            + AeTestSetup.PART_TYPES_USAGE
            + "> | /"
            + NAME
            + " addfluidcell <x> <y> <z> ["
            + AeTestSetup.FLUID_CELL_TIERS
            + "]";
    }

    @Override
    public int getRequiredPermissionLevel() {
        return 2;
    }

    @Override
    public boolean canCommandSenderUseCommand(ICommandSender sender) {
        return settings.enableTestCommands && super.canCommandSenderUseCommand(sender);
    }

    @Override
    public void processCommand(ICommandSender sender, String[] args) {
        if (!settings.enableTestCommands) {
            sendError(sender, "teadebug is disabled (enableTestCommands=false in tea.cfg).");
            return;
        }
        if (args == null || args.length < 1 || args[0] == null) {
            sendError(sender, "Usage: " + getCommandUsage(sender));
            return;
        }
        String sub = args[0].toLowerCase(Locale.ROOT);
        try {
            if ("setup".equals(sub)) {
                commandSetup(sender, args);
            } else if ("addpart".equals(sub)) {
                commandAddPart(sender, args);
            } else if ("addfluidcell".equals(sub)) {
                commandAddFluidCell(sender, args);
            } else {
                sendError(sender, "Unknown subcommand '" + args[0] + "'. Usage: " + getCommandUsage(sender));
            }
        } catch (IllegalArgumentException e) {
            sendError(sender, e.getMessage());
        } catch (IllegalStateException e) {
            sendError(sender, e.getMessage());
        } catch (RuntimeException e) {
            TeaMod.LOG.error("teadebug command failed: /" + String.join(" ", args), e);
            sendError(
                sender,
                "Command failed: " + e.getClass()
                    .getSimpleName() + ": " + e.getMessage());
        } finally {
            if (runtime != null && runtime.gateway() != null) runtime.gateway()
                .invalidate();
        }
    }

    private void commandSetup(ICommandSender sender, String[] args) {
        if (args.length != 4) {
            throw new IllegalArgumentException("Usage: /" + NAME + " setup <x> <y> <z>");
        }
        World world = requireServerWorld(sender);
        int x = parseCoord(args[1], "x");
        int y = parseCoord(args[2], "y");
        int z = parseCoord(args[3], "z");
        if (chunkLoader != null) chunkLoader.forceArea(world, x - 2, z - 2, x + 2, z + 2);
        AeTestSetup.setup(world, x, y, z);
        sendInfo(
            sender,
            "Placed AE test network anchored at " + x
                + ", "
                + y
                + ", "
                + z
                + " (controller/cable/chest + crafting CPU + interface + assembler + blank patterns; see server log for exact block coordinates).");
    }

    private void commandAddPart(ICommandSender sender, String[] args) {
        if (args.length != 6) {
            throw new IllegalArgumentException(
                "Usage: /" + NAME
                    + " addpart <x> <y> <z> <up|down|north|south|east|west> <"
                    + AeTestSetup.PART_TYPES_USAGE
                    + ">");
        }
        World world = requireServerWorld(sender);
        int x = parseCoord(args[1], "x");
        int y = parseCoord(args[2], "y");
        int z = parseCoord(args[3], "z");
        ForgeDirection side = parseSide(args[4]);
        String partType = args[5] == null ? ""
            : args[5].trim()
                .toLowerCase(Locale.ROOT);
        if (chunkLoader != null) chunkLoader.forceArea(world, x - 1, z - 1, x + 1, z + 1);
        String result = AeTestSetup.addPart(world, x, y, z, side, partType);
        sendInfo(sender, result);
    }

    private void commandAddFluidCell(ICommandSender sender, String[] args) {
        if (args.length != 4 && args.length != 5) {
            throw new IllegalArgumentException(
                "Usage: /" + NAME + " addfluidcell <x> <y> <z> [" + AeTestSetup.FLUID_CELL_TIERS + "]");
        }
        World world = requireServerWorld(sender);
        int x = parseCoord(args[1], "x");
        int y = parseCoord(args[2], "y");
        int z = parseCoord(args[3], "z");
        String tier = args.length == 5 ? args[4] : null;
        if (chunkLoader != null) chunkLoader.forceArea(world, x - 1, z - 1, x + 1, z + 1);
        String result = AeTestSetup.addFluidStorageCell(world, x, y, z, tier);
        sendInfo(sender, result);
    }

    private static ForgeDirection parseSide(String text) {
        String side = text == null ? ""
            : text.trim()
                .toLowerCase(Locale.ROOT);
        switch (side) {
            case "up":
                return ForgeDirection.UP;
            case "down":
                return ForgeDirection.DOWN;
            case "north":
                return ForgeDirection.NORTH;
            case "south":
                return ForgeDirection.SOUTH;
            case "east":
                return ForgeDirection.EAST;
            case "west":
                return ForgeDirection.WEST;
            default:
                throw new IllegalArgumentException(
                    "Invalid side '" + text + "' (expected up|down|north|south|east|west)");
        }
    }

    private static World requireServerWorld(ICommandSender sender) {
        World world = sender == null ? null : sender.getEntityWorld();
        if (world == null || world.isRemote) {
            throw new IllegalArgumentException("teadebug must be run on the server side.");
        }
        return world;
    }

    private static int parseCoord(String text, String name) {
        try {
            return Integer.parseInt(text);
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException("Invalid " + name + " '" + text + "' (expected integer)");
        }
    }

    private static void sendInfo(ICommandSender sender, String message) {
        if (sender != null) {
            sender.addChatMessage(new ChatComponentText(EnumChatFormatting.GREEN + "[teadebug] " + message));
        }
    }

    private static void sendError(ICommandSender sender, String message) {
        if (sender != null) {
            sender.addChatMessage(new ChatComponentText(EnumChatFormatting.RED + "[teadebug] ERROR: " + message));
        }
    }

    @Override
    @SuppressWarnings("rawtypes")
    public List addTabCompletionOptions(ICommandSender sender, String[] args) {
        if (args == null) return null;
        if (args.length == 1) {
            return getListOfStringsMatchingLastWord(args, new String[] { "setup", "addpart", "addfluidcell" });
        }
        if (args.length >= 2 && "addpart".equalsIgnoreCase(args[0])) {
            if (args.length == 5) {
                return getListOfStringsMatchingLastWord(args, SIDES);
            }
            if (args.length == 6) {
                return getListOfStringsMatchingLastWord(args, PART_TYPES);
            }
        }
        if (args.length == 5 && "addfluidcell".equalsIgnoreCase(args[0])) {
            return getListOfStringsMatchingLastWord(args, FLUID_CELL_TIERS);
        }
        return null;
    }
}
