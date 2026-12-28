package com.koracan.bea.ae;

import java.util.List;
import java.util.Locale;

import net.minecraft.command.CommandBase;
import net.minecraft.command.ICommandSender;
import net.minecraft.util.ChatComponentText;
import net.minecraft.util.EnumChatFormatting;
import net.minecraft.world.World;
import net.minecraftforge.common.util.ForgeDirection;

import com.koracan.bea.BeaConfig;
import com.koracan.bea.BeaMod;
import com.koracan.bea.mc.DebugChunkLoader;

/**
 * Debug command {@code /beadebug setup <x> <y> <z>} (builds the AE2 test network via {@link AeTestSetup}) and
 * {@code /beadebug addpart <x> <y> <z> <side> <part>} (adds/replaces an AE2 part on a cable bus). Inactive unless
 * {@link BeaConfig#enableTestCommands} is true.
 */
public final class AeDebugCommand extends CommandBase {

    public static final String NAME = "beadebug";

    private static final String[] SIDES = { "up", "down", "north", "south", "east", "west" };
    private static final String[] PART_TYPES = { "storage_bus", "import_bus", "export_bus", "interface",
        "level_emitter", "advanced_level_emitter" };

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
            + ">";
    }

    @Override
    public int getRequiredPermissionLevel() {
        return 2;
    }

    @Override
    public boolean canCommandSenderUseCommand(ICommandSender sender) {
        return BeaConfig.enableTestCommands && super.canCommandSenderUseCommand(sender);
    }

    @Override
    public void processCommand(ICommandSender sender, String[] args) {
        if (!BeaConfig.enableTestCommands) {
            sendError(sender, "beadebug is disabled (enableTestCommands=false in bea.cfg).");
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
            } else {
                sendError(sender, "Unknown subcommand '" + args[0] + "'. Usage: " + getCommandUsage(sender));
            }
        } catch (IllegalArgumentException e) {
            sendError(sender, e.getMessage());
        } catch (IllegalStateException e) {
            sendError(sender, e.getMessage());
        } catch (RuntimeException e) {
            BeaMod.LOG.error("beadebug command failed: /" + String.join(" ", args), e);
            sendError(
                sender,
                "Command failed: " + e.getClass()
                    .getSimpleName() + ": " + e.getMessage());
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
        DebugChunkLoader.forceArea(world, x - 2, z - 2, x + 2, z + 2);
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
        DebugChunkLoader.forceArea(world, x - 1, z - 1, x + 1, z + 1);
        String result = AeTestSetup.addPart(world, x, y, z, side, partType);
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
            throw new IllegalArgumentException("beadebug must be run on the server side.");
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
            sender.addChatMessage(new ChatComponentText(EnumChatFormatting.GREEN + "[beadebug] " + message));
        }
    }

    private static void sendError(ICommandSender sender, String message) {
        if (sender != null) {
            sender.addChatMessage(new ChatComponentText(EnumChatFormatting.RED + "[beadebug] ERROR: " + message));
        }
    }

    @Override
    @SuppressWarnings("rawtypes")
    public List addTabCompletionOptions(ICommandSender sender, String[] args) {
        if (args == null) return null;
        if (args.length == 1) {
            return getListOfStringsMatchingLastWord(args, new String[] { "setup", "addpart" });
        }
        if (args.length >= 2 && "addpart".equalsIgnoreCase(args[0])) {
            if (args.length == 5) {
                return getListOfStringsMatchingLastWord(args, SIDES);
            }
            if (args.length == 6) {
                return getListOfStringsMatchingLastWord(args, PART_TYPES);
            }
        }
        return null;
    }
}
