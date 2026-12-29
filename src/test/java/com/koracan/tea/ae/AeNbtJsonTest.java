package com.koracan.tea.ae;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTTagInt;
import net.minecraft.nbt.NBTTagList;

import org.junit.Test;

import com.google.gson.JsonObject;
import com.koracan.tea.mc.NbtJson;

public class AeNbtJsonTest {

    private static NBTTagCompound complexTag() {
        NBTTagCompound root = new NBTTagCompound();
        root.setInteger("intVal", 42);
        root.setLong("longVal", 1234567890123456789L);
        root.setString("stringVal", "hello");
        NBTTagCompound nested = new NBTTagCompound();
        nested.setBoolean("flag", true);
        root.setTag("nested", nested);
        NBTTagList list = new NBTTagList();
        list.appendTag(new NBTTagInt(1));
        list.appendTag(new NBTTagInt(2));
        root.setTag("ints", list);
        return root;
    }

    @Test
    public void delegatesToCanonicalMcNbtJson() {
        NBTTagCompound tag = complexTag();
        JsonObject json = AeNbtJson.toJson(tag);
        assertNotNull(json);
        assertEquals(NbtJson.toJson(tag), json);
        assertEquals(NbtJson.digest(NbtJson.toJson(tag)), AeNbtJson.digest(tag));
        assertEquals(NbtJson.digest(json), AeNbtJson.digest(json));
        assertEquals(
            40,
            AeNbtJson.digest(tag)
                .length());
        assertTrue(
            AeNbtJson.digest(tag)
                .matches("[0-9a-f]{40}"));
        assertEquals(NbtJson.canonicalJson(json), AeNbtJson.canonicalJson(json));
        assertEquals(
            "{\"type\":\"compound\",\"value\":{}}",
            AeNbtJson.canonicalJson(AeNbtJson.toJson(new NBTTagCompound())));
    }

    @Test
    public void nullHandling() {
        assertNull(AeNbtJson.toJson(null));
        assertEquals("", AeNbtJson.digest((NBTTagCompound) null));
        assertEquals("", AeNbtJson.digest((JsonObject) null));
    }
}
