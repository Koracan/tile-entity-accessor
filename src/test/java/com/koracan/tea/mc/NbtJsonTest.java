package com.koracan.tea.mc;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import net.minecraft.nbt.NBTTagByte;
import net.minecraft.nbt.NBTTagByteArray;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTTagDouble;
import net.minecraft.nbt.NBTTagFloat;
import net.minecraft.nbt.NBTTagInt;
import net.minecraft.nbt.NBTTagIntArray;
import net.minecraft.nbt.NBTTagList;
import net.minecraft.nbt.NBTTagLong;
import net.minecraft.nbt.NBTTagShort;
import net.minecraft.nbt.NBTTagString;

import org.junit.Test;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.google.gson.JsonPrimitive;

public class NbtJsonTest {

    private static NBTTagCompound sampleCompound() {
        NBTTagCompound root = new NBTTagCompound();
        root.setByte("byte", (byte) -128);
        root.setShort("short", (short) -32768);
        root.setInteger("int", Integer.MIN_VALUE);
        root.setLong("long", Long.MAX_VALUE);
        root.setLong("longMin", Long.MIN_VALUE);
        root.setFloat("float", 0.1f);
        root.setFloat("floatZero", 0.0f);
        root.setFloat("floatNaN", Float.NaN);
        root.setFloat("floatInf", Float.POSITIVE_INFINITY);
        root.setDouble("double", 0.1d);
        root.setDouble("doubleNegInf", Double.NEGATIVE_INFINITY);
        root.setDouble("doubleNaN", Double.NaN);
        root.setString("string", "h\u00e9llo \"world\" \\ slash\nline");
        root.setByteArray("byteArray", new byte[] { -128, -1, 0, 1, 127 });
        root.setIntArray("intArray", new int[] { Integer.MIN_VALUE, -1, 0, 1, Integer.MAX_VALUE });

        NBTTagCompound nested = new NBTTagCompound();
        nested.setBoolean("flag", true);
        nested.setString("name", "inner");
        root.setTag("nested", nested);

        NBTTagList compounds = new NBTTagList();
        NBTTagCompound c1 = new NBTTagCompound();
        c1.setByte("id", (byte) 1);
        NBTTagCompound c2 = new NBTTagCompound();
        c2.setByte("id", (byte) 2);
        c2.setString("text", "two");
        compounds.appendTag(c1);
        compounds.appendTag(c2);
        root.setTag("listCompounds", compounds);

        NBTTagList ints = new NBTTagList();
        ints.appendTag(new NBTTagInt(-5));
        ints.appendTag(new NBTTagInt(0));
        ints.appendTag(new NBTTagInt(123456));
        root.setTag("listInts", ints);

        NBTTagList strings = new NBTTagList();
        strings.appendTag(new NBTTagString("a"));
        strings.appendTag(new NBTTagString(""));
        root.setTag("listStrings", strings);

        NBTTagList doubles = new NBTTagList();
        doubles.appendTag(new NBTTagDouble(1.5d));
        doubles.appendTag(new NBTTagDouble(-2.25d));
        root.setTag("listDoubles", doubles);

        NBTTagList longs = new NBTTagList();
        longs.appendTag(new NBTTagLong(Long.MAX_VALUE));
        longs.appendTag(new NBTTagLong(Long.MIN_VALUE));
        root.setTag("listLongs", longs);

        NBTTagList byteArrays = new NBTTagList();
        byteArrays.appendTag(new NBTTagByteArray(new byte[] { -1, 2 }));
        root.setTag("listByteArrays", byteArrays);

        NBTTagList intArrays = new NBTTagList();
        intArrays.appendTag(new NBTTagIntArray(new int[] { -7, 42 }));
        root.setTag("listIntArrays", intArrays);

        NBTTagList empty = new NBTTagList();
        root.setTag("emptyList", empty);

        NBTTagList listOfLists = new NBTTagList();
        NBTTagList l1 = new NBTTagList();
        l1.appendTag(new NBTTagByte((byte) 5));
        NBTTagList l2 = new NBTTagList();
        l2.appendTag(new NBTTagByte((byte) 6));
        listOfLists.appendTag(l1);
        listOfLists.appendTag(l2);
        root.setTag("listOfLists", listOfLists);

        root.setTag("emptyCompound", new NBTTagCompound());
        return root;
    }

    @Test
    public void roundTripsEveryTagTypeIncludingNestedStructures() {
        NBTTagCompound original = sampleCompound();
        JsonObject json = NbtJson.toJson(original);
        NBTTagCompound decoded = NbtJson.toNbt(json);
        JsonObject reencoded = NbtJson.toJson(decoded);
        assertEquals(json, reencoded);

        // Also make sure the binary NBT content matches structurally for non-NaN fields.
        NBTTagCompound copy = (NBTTagCompound) original.copy();
        copy.removeTag("floatNaN");
        copy.removeTag("doubleNaN");
        NBTTagCompound decodedCopy = (NBTTagCompound) decoded.copy();
        decodedCopy.removeTag("floatNaN");
        decodedCopy.removeTag("doubleNaN");
        assertEquals(copy, decodedCopy);

        // NaN survives through the special string encoding.
        assertTrue(
            Float.isNaN(
                NbtJson.toNbt(json)
                    .getFloat("floatNaN")));
        assertTrue(
            Double.isNaN(
                NbtJson.toNbt(json)
                    .getDouble("doubleNaN")));
    }

    @Test
    public void directCompoundDigestMatchesJsonDigest() {
        NBTTagCompound tag = sampleCompound();
        assertEquals(NbtJson.digest(NbtJson.toJson(tag)), NbtJson.digest(tag));
        assertEquals(NbtJson.digest(NbtJson.toJson(new NBTTagCompound())), NbtJson.digest(new NBTTagCompound()));
    }

    @Test
    public void jsonCarriesExplicitTypeTags() {
        JsonObject root = NbtJson.toJson(sampleCompound());
        assertEquals(
            "compound",
            root.get("type")
                .getAsString());
        JsonObject values = root.getAsJsonObject("value");
        assertEquals(
            "byte",
            values.getAsJsonObject("byte")
                .get("type")
                .getAsString());
        assertEquals(
            -128,
            values.getAsJsonObject("byte")
                .get("value")
                .getAsInt());
        assertEquals(
            "short",
            values.getAsJsonObject("short")
                .get("type")
                .getAsString());
        assertEquals(
            "int",
            values.getAsJsonObject("int")
                .get("type")
                .getAsString());
        JsonObject longTag = values.getAsJsonObject("long");
        assertEquals(
            "long",
            longTag.get("type")
                .getAsString());
        assertTrue(
            longTag.get("value")
                .getAsJsonPrimitive()
                .isString());
        assertEquals(
            Long.toString(Long.MAX_VALUE),
            longTag.get("value")
                .getAsString());
        assertEquals(
            "float",
            values.getAsJsonObject("float")
                .get("type")
                .getAsString());
        assertEquals(
            "double",
            values.getAsJsonObject("double")
                .get("type")
                .getAsString());
        assertEquals(
            "NaN",
            values.getAsJsonObject("floatNaN")
                .get("value")
                .getAsString());
        assertEquals(
            "Infinity",
            values.getAsJsonObject("floatInf")
                .get("value")
                .getAsString());
        assertEquals(
            "-Infinity",
            values.getAsJsonObject("doubleNegInf")
                .get("value")
                .getAsString());
        assertEquals(
            "string",
            values.getAsJsonObject("string")
                .get("type")
                .getAsString());
        JsonObject byteArray = values.getAsJsonObject("byteArray");
        assertEquals(
            "byte[]",
            byteArray.get("type")
                .getAsString());
        JsonArray byteValues = byteArray.getAsJsonArray("value");
        assertEquals(5, byteValues.size());
        assertEquals(
            -128,
            byteValues.get(0)
                .getAsInt());
        assertEquals(
            127,
            byteValues.get(4)
                .getAsInt());
        assertEquals(
            "int[]",
            values.getAsJsonObject("intArray")
                .get("type")
                .getAsString());
        JsonObject list = values.getAsJsonObject("listCompounds");
        assertEquals(
            "list",
            list.get("type")
                .getAsString());
        assertEquals(
            "compound",
            list.get("elementType")
                .getAsString());
        assertEquals(
            2,
            list.getAsJsonArray("value")
                .size());
        assertEquals(
            "end",
            values.getAsJsonObject("emptyList")
                .get("elementType")
                .getAsString());
    }

    @Test
    public void encodesAndDecodesSingleTags() {
        assertTagRoundTrip(new NBTTagByte((byte) 7));
        assertTagRoundTrip(new NBTTagShort((short) -3));
        assertTagRoundTrip(new NBTTagInt(42));
        assertTagRoundTrip(new NBTTagLong(1234567890123456789L));
        assertTagRoundTrip(new NBTTagFloat(-1.25f));
        assertTagRoundTrip(new NBTTagDouble(2.5d));
        assertTagRoundTrip(new NBTTagString("value"));
        assertTagRoundTrip(new NBTTagByteArray(new byte[] { -3, 4 }));
        assertTagRoundTrip(new NBTTagIntArray(new int[] { -9, 10 }));
        NBTTagCompound c = new NBTTagCompound();
        c.setString("k", "v");
        assertTagRoundTrip(c);
        NBTTagList list = new NBTTagList();
        list.appendTag(new NBTTagString("x"));
        assertTagRoundTrip(list);
    }

    private static void assertTagRoundTrip(net.minecraft.nbt.NBTBase tag) {
        JsonObject json = NbtJson.toJsonTag(tag);
        assertEquals(
            tag.getId(),
            NbtJson.toNbtTag(json)
                .getId());
        assertEquals(json, NbtJson.toJsonTag(NbtJson.toNbtTag(json)));
    }

    @Test
    public void preservesEmptyListElementType() {
        JsonObject json = new JsonParser().parse("{\"type\":\"list\",\"elementType\":\"string\",\"value\":[]}")
            .getAsJsonObject();
        net.minecraft.nbt.NBTBase tag = NbtJson.toNbtTag(json);
        assertEquals(json, NbtJson.toJsonTag(tag));
    }

    @Test
    public void canonicalJsonSortsKeysRecursivelyAndIsCompact() {
        JsonObject a = new JsonObject();
        a.addProperty("b", 2);
        a.addProperty("a", 1);
        JsonObject nested = new JsonObject();
        nested.addProperty("z", true);
        nested.addProperty("y", "txt");
        a.add("c", nested);
        JsonArray arr = new JsonArray();
        arr.add(new JsonPrimitive(3));
        arr.add(new JsonPrimitive(1));
        arr.add(new JsonPrimitive(2));
        a.add("d", arr);

        String canonical = NbtJson.canonicalJson(a);
        assertEquals("{\"a\":1,\"b\":2,\"c\":{\"y\":\"txt\",\"z\":true},\"d\":[3,1,2]}", canonical);

        JsonObject b = new JsonObject();
        b.add("d", arr);
        b.add("c", nested);
        b.addProperty("a", 1);
        b.addProperty("b", 2);
        assertEquals(canonical, NbtJson.canonicalJson(b));
        assertEquals(NbtJson.digest(a), NbtJson.digest(b));
    }

    @Test
    public void digestIsLowercaseSha1OfCanonicalJson() {
        JsonObject json = new JsonParser()
            .parse("{\"type\":\"compound\",\"value\":{\"a\":{\"type\":\"int\",\"value\":1}}}")
            .getAsJsonObject();
        String digest = NbtJson.digest(json);
        assertEquals("d2f449e68517ab6b1be291b9bbd0846b32fd5c44", digest);
        assertEquals(40, digest.length());
        assertFalse(digest.matches(".*[A-F].*"));
        assertEquals("", McItemCodec.digest(null));
        assertEquals(digest, McItemCodec.digest(json));
    }

    @Test
    public void rejectsMalformedInput() {
        expectIllegalArgument(() -> NbtJson.toNbt(new JsonObject()));
        expectIllegalArgument(() -> NbtJson.toNbt(parse("{\"type\":\"int\",\"value\":1}")));
        expectIllegalArgument(() -> NbtJson.toNbt(parse("{\"type\":\"unknown\",\"value\":1}")));
        expectIllegalArgument(
            () -> NbtJson.toNbt(parse("{\"type\":\"compound\",\"value\":{\"x\":{\"type\":\"byte\",\"value\":128}}}")));
        expectIllegalArgument(
            () -> NbtJson.toNbt(parse("{\"type\":\"compound\",\"value\":{\"x\":{\"type\":\"int\"}}}")));
        expectIllegalArgument(
            () -> NbtJson.toNbt(
                parse(
                    "{\"type\":\"compound\",\"value\":{\"x\":{\"type\":\"list\",\"elementType\":\"int\",\"value\":\"no\"}}}")));
        expectIllegalArgument(() -> NbtJson.toNbtTag(parse("{\"type\":\"end\"}")));
    }

    private static JsonObject parse(String s) {
        return new JsonParser().parse(s)
            .getAsJsonObject();
    }

    private static void expectIllegalArgument(Runnable r) {
        try {
            r.run();
            fail("Expected IllegalArgumentException");
        } catch (IllegalArgumentException expected) {
            // ok
        }
    }
}
