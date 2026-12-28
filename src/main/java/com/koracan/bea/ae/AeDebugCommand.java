package com.koracan.bea.ae;

import java.util.List;

import net.minecraft.command.CommandBase;
import net.minecraft.command.ICommandSender;
import net.minecraft.command.WrongUsageException;
import net.minecraft.util.ChatComponentText;
import net.minecraft.util.EnumChatFormatting;
import net.minecraft.world.World;

import com.koracan.bea.BeaConfig;

/**
 * Debug command {@code /beadebug setup <x> <y> <z>} that builds a minimal AE2 test network via
 * {@link AeTestSetup}. Inactive unless {@link BeaConfig#enableTestCommands} is true.
 */
public final class AeDebugCommand extends CommandBase {

    public static final String NAME = "beadebug";

    @Override
    public String getCommandName() {
        return NAME;
    }

    @Override
    public String getCommandUsage(ICommandSender sender) {
        return "/" + NAME + " setup <x> <y> <z>";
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
            sender.addChatMessage(
                new ChatComponentText(
                    EnumChatFormatting.RED + "beadebug is disabled (enableTestCommands=false in bea.cfg)."));
            return;
        }
        if (args == null || args.length < 4 || !"setup".equalsIgnoreCase(args[0])) {
            throw new WrongUsageException(getCommandUsage(sender), new Object[0]);
        }
        int x = parseInt(sender, args[1]);
        int y = parseInt(sender, args[2]);
        int z = parseInt(sender, args[3]);
        World world = sender.getEntityWorld();
        if (world == null || world.isRemote) {
            sender.addChatMessage(
                new ChatComponentText(EnumChatFormatting.RED + "beadebug setup must be run on the server side."));
            return;
        }
        com.koracan.bea.mc.DebugChunkLoader.forceArea(world, x - 2, z - 2, x + 2, z + 2);
        AeTestSetup.setup(world, x, y, z);
        sender.addChatMessage(
            new ChatComponentText(
                EnumChatFormatting.GREEN + "Placed AE test network anchored at "
                    + x
                    + ", "
                    + y
                    + ", "
                    + z
                    + " (see server log for exact block coordinates)."));
    }

    @Override
    @SuppressWarnings("rawtypes")
    public List addTabCompletionOptions(ICommandSender sender, String[] args) {
        if (args != null && args.length == 1) {
            return getListOfStringsMatchingLastWord(args, new String[] { "setup" });
        }
        return null;
    }
}
