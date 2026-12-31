package com.koracan.tea.mc;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;

import org.junit.Test;

import com.koracan.tea.model.ItemLookup;
import com.koracan.tea.model.ItemStackData;

public class McItemCodecTest {

    public static class PlainItem extends Item {

        @Override
        public String getItemStackDisplayName(ItemStack stack) {
            return "Plain";
        }
    }

    private static ItemStack taggedStack() {
        NBTTagCompound tag = new NBTTagCompound();
        tag.setInteger("charge", 9);
        tag.setString("owner", "steve");
        ItemStack stack = new ItemStack(new PlainItem(), 3, 2);
        stack.setTagCompound(tag);
        return stack;
    }

    @Test
    public void compactConversionKeepsDigestWithoutMaterializingJson() {
        ItemStack stack = taggedStack();
        ItemStackData full = McItemCodec.toData(stack);
        ItemStackData compact = McItemCodec.toData(stack, false);
        ItemStackData light = McItemCodec.toDataLight(stack);

        assertNotNull(full.nbt);
        assertEquals(NbtJson.digest(full.nbt), full.nbtDigest);
        assertNull(compact.nbt);
        assertEquals(full.nbtDigest, compact.nbtDigest);
        assertTrue(compact.hasNbt);
        assertTrue(compact.hasNbtIdentity());
        assertFalse(compact.hasNbtJson());

        assertNull(light.nbt);
        assertEquals("", light.nbtDigest);
        assertTrue(light.hasNbt);
        assertFalse(light.hasNbtIdentity());
        assertFalse(light.hasNbtJson());
        assertEquals(full.item, light.item);
        assertEquals(full.meta, light.meta);
        assertEquals(full.count, light.count);
        assertEquals(full.display, light.display);
    }

    @Test
    public void noTagUsesFastUntaggedPathAndEmptyTagKeepsNbtPresence() {
        ItemStack plain = new ItemStack(new PlainItem(), 5, 0);
        ItemStackData light = McItemCodec.toDataLight(plain);
        assertFalse(light.hasNbt);
        assertEquals("", light.nbtDigest);

        ItemStack emptyTag = new ItemStack(new PlainItem(), 5, 0);
        emptyTag.setTagCompound(new NBTTagCompound());
        ItemStackData empty = McItemCodec.toData(emptyTag, true);
        assertNotNull(empty.nbt);
        assertTrue(empty.hasNbt);
        assertEquals(NbtJson.digest(empty.nbt), empty.nbtDigest);
    }

    @Test
    public void compactJsonWithDigestOnlyDataStillReportsDigest() {
        ItemStackData compact = McItemCodec.toData(taggedStack(), false);
        com.google.gson.JsonObject json = compact.toJson(false, ItemLookup.empty());
        assertEquals(
            compact.nbtDigest,
            json.get("nbtDigest")
                .getAsString());
        assertFalse(json.has("nbt"));
    }
}
