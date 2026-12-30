package com.koracan.tea.mc;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import net.minecraft.command.ICommand;

import org.junit.Test;

import com.koracan.tea.TeaConfig;
import com.koracan.tea.ae.AeDebugCommand;
import com.koracan.tea.ae.AeTestSetup;

public class TeaDebugCommandTest {

    @Test
    public void commandIsPublicICommandNamedTea() throws Exception {
        TeaDebugCommand cmd = new TeaDebugCommand();
        assertTrue(cmd instanceof ICommand);
        assertNotNull(
            ICommand.class.getMethod("processCommand", net.minecraft.command.ICommandSender.class, String[].class));
        assertEquals("tea", cmd.getCommandName());
        assertTrue(
            cmd.getCommandUsage(null)
                .contains("cokeoven"));
        assertFalse(cmd.isUsernameIndex(new String[] { "debug", "dump" }, 1));
    }

    @Test
    public void commandIsInactiveWhenTestCommandsDisabled() {
        boolean old = TeaConfig.enableTestCommands;
        try {
            TeaConfig.enableTestCommands = false;
            TeaDebugCommand cmd = new TeaDebugCommand();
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
            TeaConfig.enableTestCommands = old;
        }
    }

    @Test
    public void parseItemSpecSupportsOptionalMetadata() {
        TeaDebugCommand.ItemSpec plain = TeaDebugCommand.parseItemSpec("minecraft:coal");
        assertEquals("minecraft:coal", plain.registryName);
        assertEquals(0, plain.meta);

        TeaDebugCommand.ItemSpec withMeta = TeaDebugCommand.parseItemSpec("minecraft:wool@14");
        assertEquals("minecraft:wool", withMeta.registryName);
        assertEquals(14, withMeta.meta);

        TeaDebugCommand.ItemSpec blankPattern = TeaDebugCommand
            .parseItemSpec("appliedenergistics2:item.ItemMultiMaterial@52");
        assertEquals("appliedenergistics2:item.ItemMultiMaterial", blankPattern.registryName);
        assertEquals(52, blankPattern.meta);

        TeaDebugCommand.ItemSpec alias = TeaDebugCommand.parseItemSpec(":gmi@11305");
        assertEquals("gregtech:gt.metaitem.01", alias.registryName);
        assertEquals(11305, alias.meta);
    }

    @Test(expected = IllegalArgumentException.class)
    public void parseItemSpecRejectsNonNumericMetadata() {
        TeaDebugCommand.parseItemSpec("minecraft:wool@red");
    }

    @Test(expected = IllegalArgumentException.class)
    public void parseItemSpecRejectsEmptyMetadata() {
        TeaDebugCommand.parseItemSpec("minecraft:wool@");
    }

    @Test(expected = IllegalArgumentException.class)
    public void parseItemSpecRejectsNegativeMetadata() {
        TeaDebugCommand.parseItemSpec("minecraft:wool@-1");
    }

    @Test
    public void usageDocumentsNewSyntax() {
        TeaDebugCommand cmd = new TeaDebugCommand();
        String usage = cmd.getCommandUsage(null);
        assertTrue(usage.contains("<item[@meta]>"));
        assertTrue(usage.contains("/tea debug tank <x> <y> <z> <fluid> <amount>"));
        assertTrue(usage.contains("/tea debug chat <playerName> <text...>"));
        assertTrue(
            cmd.addTabCompletionOptions(null, new String[] { "debug", "" })
                .contains("tank"));
        assertTrue(
            cmd.addTabCompletionOptions(null, new String[] { "debug", "" })
                .contains("chat"));
    }

    @Test
    public void teadebugUsageAndCompletionIncludeAe2fcHelpers() {
        AeDebugCommand cmd = new AeDebugCommand();
        String usage = cmd.getCommandUsage(null);
        assertTrue(usage.contains("fluid_storage_bus"));
        assertTrue(usage.contains("addfluidcell"));
        assertTrue(AeTestSetup.PART_TYPES_USAGE.contains("fluid_storage_bus"));
        assertTrue(
            cmd.addTabCompletionOptions(null, new String[] { "addpart", "0", "0", "0", "south", "" })
                .contains("fluid_storage_bus"));
        assertTrue(
            cmd.addTabCompletionOptions(null, new String[] { "addfluidcell", "0", "0", "0", "" })
                .contains("4k"));
        assertTrue(
            cmd.addTabCompletionOptions(null, new String[] { "" })
                .contains("addfluidcell"));
    }
}
