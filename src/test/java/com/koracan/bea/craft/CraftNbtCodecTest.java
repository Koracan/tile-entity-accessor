package com.koracan.bea.craft;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertTrue;

import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTTagDouble;
import net.minecraft.nbt.NBTTagFloat;
import net.minecraft.nbt.NBTTagInt;
import net.minecraft.nbt.NBTTagList;

import org.junit.Test;

import com.google.gson.JsonObject;

public class CraftNbtCodecTest {

    @Test
    public void typedNbtJsonRoundTripsNestedStructures() {
        NBTTagCompound root = new NBTTagCompound();
        root.setByte("b", (byte) -7);
        root.setShort("s", (short) 30000);
        root.setInteger("i", 123456789);
        root.setLong("l", 922337203685477580L);
        root.setFloat("f", 1.5f);
        root.setDouble("d", -2.25d);
        root.setString("str", "hello \"world\" \\ line\nbreak");
        root.setByteArray("ba", new byte[] { 1, -2, 127 });
        root.setIntArray("ia", new int[] { 1, -2, Integer.MAX_VALUE });

        NBTTagCompound nested = new NBTTagCompound();
        nested.setString("x", "y");
        nested.setBoolean("flag", true);
        root.setTag("nested", nested);

        NBTTagList ints = new NBTTagList();
        ints.appendTag(new NBTTagInt(1));
        ints.appendTag(new NBTTagInt(2));
        root.setTag("ints", ints);

        NBTTagList compounds = new NBTTagList();
        NBTTagCompound child = new NBTTagCompound();
        child.setString("name", "first");
        compounds.appendTag(child);
        NBTTagCompound child2 = new NBTTagCompound();
        child2.setDouble("value", 3.5);
        compounds.appendTag(child2);
        root.setTag("compounds", compounds);

        JsonObject json = CraftNbtCodec.toJson(root);
        assertEquals(
            "compound",
            json.get("type")
                .getAsString());
        NBTTagCompound restored = CraftNbtCodec.fromJson(json);
        JsonObject reencoded = CraftNbtCodec.toJson(restored);
        assertEquals(json, reencoded);

        String digest = CraftNbtCodec.digest(json);
        assertEquals(40, digest.length());
        assertEquals(digest, CraftNbtCodec.digest(reencoded));

        root.setInteger("i", 123456790);
        assertNotEquals(digest, CraftNbtCodec.digest(CraftNbtCodec.toJson(root)));
    }

    @Test
    public void digestCanonicalizesCompoundKeyOrder() {
        NBTTagCompound a = new NBTTagCompound();
        a.setInteger("z", 1);
        a.setString("a", "b");
        NBTTagCompound b = new NBTTagCompound();
        b.setString("a", "b");
        b.setInteger("z", 1);
        assertEquals(CraftNbtCodec.digest(CraftNbtCodec.toJson(a)), CraftNbtCodec.digest(CraftNbtCodec.toJson(b)));
    }

    @Test
    public void specialFloatingPointValuesRoundTrip() {
        NBTTagCompound root = new NBTTagCompound();
        root.setFloat("nan", Float.NaN);
        root.setFloat("inf", Float.POSITIVE_INFINITY);
        root.setDouble("dnan", Double.NaN);
        root.setDouble("dinf", Double.NEGATIVE_INFINITY);
        root.setTag("rawFloat", new NBTTagFloat(2.5f));
        root.setTag("rawDouble", new NBTTagDouble(7.25d));
        JsonObject json = CraftNbtCodec.toJson(root);
        NBTTagCompound restored = CraftNbtCodec.fromJson(json);
        assertEquals(json, CraftNbtCodec.toJson(restored));
        assertTrue(Float.isNaN(restored.getFloat("nan")));
        assertEquals(Float.POSITIVE_INFINITY, restored.getFloat("inf"), 0.0f);
        assertEquals(Double.NEGATIVE_INFINITY, restored.getDouble("dinf"), 0.0d);
    }
}
