package com.koracan.tea.mc;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import com.koracan.tea.TeaSettings;

public class TeaDebugCommandTest {

    @Test
    public void commandIsInactiveWhenTestCommandsDisabled() {
        TeaDebugCommand cmd = new TeaDebugCommand(TeaSettings.defaults(), null, null);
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
    }

    @Test
    public void parseItemSpecSupportsOptionalMetadata() {
        TeaDebugCommand.ItemSpec plain = TeaDebugCommand.parseItemSpec("minecraft:coal");
        assertEquals("minecraft:coal", plain.item.registryName());
        assertEquals(0, plain.meta);

        TeaDebugCommand.ItemSpec withMeta = TeaDebugCommand.parseItemSpec("minecraft:wool@14");
        assertEquals("minecraft:wool", withMeta.item.registryName());
        assertEquals(14, withMeta.meta);

        TeaDebugCommand.ItemSpec blankPattern = TeaDebugCommand
            .parseItemSpec("appliedenergistics2:item.ItemMultiMaterial@52");
        assertEquals("appliedenergistics2:item.ItemMultiMaterial", blankPattern.item.registryName());
        assertEquals(52, blankPattern.meta);

        TeaDebugCommand.ItemSpec aliased = TeaDebugCommand.parseItemSpec(":gmi@11305");
        assertEquals("gregtech:gt.metaitem.01", aliased.item.registryName());
        assertEquals(":gmi", aliased.item.externalId());
        assertEquals(11305, aliased.meta);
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

}
