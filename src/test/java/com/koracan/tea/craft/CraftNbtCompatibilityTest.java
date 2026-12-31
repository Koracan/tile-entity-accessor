package com.koracan.tea.craft;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;

import java.lang.reflect.Method;

import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagByteArray;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTTagList;
import net.minecraft.nbt.NBTTagString;

import org.junit.Test;

import com.koracan.tea.mc.NbtJson;
import com.koracan.tea.model.ItemStackData;

public class CraftNbtCompatibilityTest {

    public static class TaggedItem extends Item {
    }

    @Test
    public void craftNbtRoundTripsThroughProtocolCodecForListAndByteArrayTags() throws Exception {
        Item item = new TaggedItem();
        registerItem(item, "tea_test:forging_hammer");

        NBTTagCompound tag = new NBTTagCompound();
        NBTTagList lore = new NBTTagList();
        lore.appendTag(new NBTTagString("forged"));
        tag.setTag("Lore", lore);
        tag.setTag("bytes", new NBTTagByteArray(new byte[] { 1, -2, 127 }));
        tag.setLong("long", Long.MAX_VALUE);

        ItemStack stack = new ItemStack(item, 1, 0);
        stack.setTagCompound(tag);

        ItemStackData data = McItemCodec.fromStack(stack);
        assertNotNull(data);
        assertNotNull(data.nbt);
        assertEquals(NbtJson.digest(data.nbt), data.nbtDigest);
        assertEquals(com.koracan.tea.mc.McItemCodec.toData(stack).nbtDigest, data.nbtDigest);

        ItemStack restored = com.koracan.tea.mc.McItemCodec.toStack(data);
        assertNotNull(restored);
        assertEquals(tag, restored.getTagCompound());
    }

    private static void registerItem(Item item, String name) throws Exception {
        Method addObjectRaw = Class.forName("cpw.mods.fml.common.registry.FMLControlledNamespacedRegistry")
            .getDeclaredMethod("addObjectRaw", int.class, String.class, Object.class);
        addObjectRaw.setAccessible(true);
        addObjectRaw.invoke(Item.itemRegistry, Integer.valueOf(30001), name, item);
    }
}
