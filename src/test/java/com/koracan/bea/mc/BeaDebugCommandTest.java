package com.koracan.bea.mc;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import net.minecraft.command.ICommand;

import org.junit.Test;

import com.koracan.bea.BeaConfig;

public class BeaDebugCommandTest {

    @Test
    public void commandIsPublicICommandNamedBea() throws Exception {
        BeaDebugCommand cmd = new BeaDebugCommand();
        assertTrue(cmd instanceof ICommand);
        assertNotNull(
            ICommand.class.getMethod("processCommand", net.minecraft.command.ICommandSender.class, String[].class));
        assertEquals("bea", cmd.getCommandName());
        assertTrue(
            cmd.getCommandUsage(null)
                .contains("cokeoven"));
        assertFalse(cmd.isUsernameIndex(new String[] { "debug", "dump" }, 1));
    }

    @Test
    public void commandIsInactiveWhenTestCommandsDisabled() {
        boolean old = BeaConfig.enableTestCommands;
        try {
            BeaConfig.enableTestCommands = false;
            BeaDebugCommand cmd = new BeaDebugCommand();
            assertFalse(cmd.canCommandSenderUseCommand(null));
            final StringBuilder messages = new StringBuilder();
            net.minecraft.command.ICommandSender sender = new net.minecraft.command.ICommandSender() {

                @Override
                public String getCommandSenderName() {
                    return "test";
                }

                @Override
                public net.minecraft.util.IChatComponent func_145748_c_() {
                    return new net.minecraft.util.ChatComponentText("test");
                }

                @Override
                public void addChatMessage(net.minecraft.util.IChatComponent message) {
                    messages.append(message.getUnformattedText())
                        .append("\n");
                }

                @Override
                public boolean canCommandSenderUseCommand(int permissionLevel, String command) {
                    return true;
                }

                @Override
                public net.minecraft.util.ChunkCoordinates getPlayerCoordinates() {
                    return null;
                }

                @Override
                public net.minecraft.world.World getEntityWorld() {
                    return null;
                }
            };
            cmd.processCommand(sender, new String[] { "debug", "dump", "0", "0", "0" });
            assertTrue(
                messages.toString()
                    .contains("disabled"));
        } finally {
            BeaConfig.enableTestCommands = old;
        }
    }
}
