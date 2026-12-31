package com.koracan.tea.chat;

import java.util.Collections;
import java.util.List;

import net.minecraft.command.CommandBase;
import net.minecraft.command.ICommandSender;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.util.ChatComponentText;

import com.koracan.tea.TeaMod;
import com.koracan.tea.TeaRuntime;
import com.koracan.tea.rpc.RpcException;

/**
 * {@code /teabot <message...>}: player-only explicit chat request. Enqueues the message for the external agent and
 * sends a private feedback line to the sender; the request itself is never broadcast.
 */
public class TeaBotCommand extends CommandBase {

    private final TeaRuntime runtime;

    public TeaBotCommand(TeaRuntime runtime) {
        this.runtime = runtime;
    }

    @Override
    public String getCommandName() {
        return "teabot";
    }

    @Override
    public String getCommandUsage(ICommandSender sender) {
        return "/teabot <message...>";
    }

    @Override
    public List<String> getCommandAliases() {
        return Collections.emptyList();
    }

    @Override
    public boolean canCommandSenderUseCommand(ICommandSender sender) {
        return true;
    }

    @Override
    public List<String> addTabCompletionOptions(ICommandSender sender, String[] args) {
        return null;
    }

    @Override
    public boolean isUsernameIndex(String[] args, int index) {
        return false;
    }

    @Override
    public void processCommand(ICommandSender sender, String[] args) {
        if (!(sender instanceof EntityPlayer)) {
            sendError(sender, "Only players can use /teabot");
            return;
        }
        String text = args == null ? ""
            : String.join(" ", args)
                .trim();
        if (text.isEmpty()) {
            sendError(sender, "Usage: " + getCommandUsage(sender));
            return;
        }
        if (runtime == null || runtime.chatService() == null) {
            sendError(sender, "Agent chat is not available (server runtime is not running)");
            return;
        }
        EntityPlayer player = (EntityPlayer) sender;
        try {
            ChatPosition pos = new ChatPosition(
                player.worldObj.provider.dimensionId,
                player.posX,
                player.posY,
                player.posZ);
            runtime.chatService()
                .enqueue(player.getCommandSenderName(), String.valueOf(player.getUniqueID()), pos, text);
            sendInfo(sender, "Sent to agent");
        } catch (RpcException e) {
            sendError(sender, e.getMessage());
        } catch (RuntimeException e) {
            TeaMod.LOG.error("teabot command failed", e);
            sendError(sender, "Failed to queue message: " + e.getMessage());
        }
    }

    private static void sendInfo(ICommandSender sender, String message) {
        if (sender != null) sender.addChatMessage(new ChatComponentText("[tea] " + message));
    }

    private static void sendError(ICommandSender sender, String message) {
        if (sender != null) sender.addChatMessage(new ChatComponentText("[tea] ERROR: " + message));
    }
}
