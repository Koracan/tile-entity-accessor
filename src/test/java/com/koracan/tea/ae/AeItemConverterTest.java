package com.koracan.tea.ae;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;

import org.junit.Test;

import com.google.gson.JsonObject;
import com.koracan.tea.model.ItemLookup;
import com.koracan.tea.model.ItemStackData;

public class AeItemConverterTest {

    public static class TestItem extends Item {

        @Override
        public String getItemStackDisplayName(ItemStack stack) {
            return "Test Display";
        }
    }

    @Test
    public void fromFieldsWithNbtIncludesTypedJsonAndDigest() {
        NBTTagCompound tag = new NBTTagCompound();
        tag.setInteger("charge", 9);
        tag.setString("owner", "steve");
        ItemStackData data = AeItemConverter.fromFields("minecraft:coal", 2, 65, "Coal", tag);
        assertEquals("minecraft:coal", data.item.registryName());
        assertEquals(2, data.meta);
        assertEquals(65, data.count);
        assertEquals("Coal", data.display);
        assertNotNull(data.nbt);
        assertEquals(
            "compound",
            data.nbt.get("type")
                .getAsString());
        assertEquals(AeNbtJson.digest(tag), data.nbtDigest);
        assertEquals(40, data.nbtDigest.length());

        JsonObject compact = data.toJson(false, ItemLookup.empty());
        assertEquals(
            "minecraft:coal",
            compact.get("item")
                .getAsString());
        assertEquals(
            2,
            compact.get("meta")
                .getAsInt());
        assertEquals(
            65,
            compact.get("count")
                .getAsInt());
        assertFalse(compact.has("nbt"));
        assertEquals(
            data.nbtDigest,
            compact.get("nbtDigest")
                .getAsString());

        JsonObject full = data.toJson(true, ItemLookup.empty());
        assertTrue(full.has("nbt"));
        assertEquals(data.nbt, full.get("nbt"));
    }

    @Test
    public void fromFieldsWithoutNbtOmitsNbtAndDigest() {
        ItemStackData data = AeItemConverter.fromFields("minecraft:stone", 0, 1, "Stone", null);
        assertNull(data.nbt);
        assertEquals("", data.nbtDigest);
        JsonObject json = data.toJson(false, ItemLookup.empty());
        assertFalse(json.has("nbt"));
        assertFalse(json.has("nbtDigest"));
        assertFalse(json.has("meta"));
    }

    @Test
    public void clampsLongCountsToIntRange() {
        assertEquals(0, AeItemConverter.clampCount(0));
        assertEquals(0, AeItemConverter.clampCount(-5));
        assertEquals(5, AeItemConverter.clampCount(5));
        assertEquals(Integer.MAX_VALUE, AeItemConverter.clampCount((long) Integer.MAX_VALUE + 1));
        assertEquals(Integer.MAX_VALUE, AeItemConverter.clampCount(Long.MAX_VALUE));
    }

    @Test
    public void convertsItemStackUsingMetadataAndExplicitStackSize() {
        Item testItem = new TestItem();
        ItemStack mcStack = new ItemStack(testItem, 1, 3);
        NBTTagCompound tag = new NBTTagCompound();
        tag.setInteger("tier", 4);
        mcStack.setTagCompound(tag);

        ItemStackData data = AeItemConverter.fromItemStack(mcStack, 77L);
        assertNotNull(data);
        // The test JVM has no FML bootstrapped item registry, so the unregistered test item has no registry name.
        assertEquals("", data.item.registryName());
        assertEquals(3, data.meta);
        assertEquals(77, data.count);
        assertEquals("Test Display", data.display);
        assertNotNull(data.nbt);
        assertEquals(AeNbtJson.digest(tag), data.nbtDigest);
    }

    @Test
    public void convertsItemStackWithoutNbt() {
        Item testItem = new TestItem();
        ItemStack mcStack = new ItemStack(testItem, 1, 0);
        ItemStackData data = AeItemConverter.fromItemStack(mcStack, 2L);
        assertNotNull(data);
        assertEquals("", data.item.registryName());
        assertEquals(2, data.count);
        assertNull(data.nbt);
        assertEquals("", data.nbtDigest);
    }

    @Test
    public void nullItemStackReturnsNull() {
        assertNull(AeItemConverter.fromItemStack(null, 1L));
    }
}
