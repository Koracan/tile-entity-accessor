package com.koracan.bea.ae;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import net.minecraft.nbt.NBTTagByte;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTTagInt;
import net.minecraft.nbt.NBTTagList;

import org.junit.Test;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;

public class AeNbtJsonTest {

    @Test
    public void convertsAllPrimitiveAndArrayTypes() {
        NBTTagCompound root = new NBTTagCompound();
        root.setByte("byteVal", (byte) -5);
        root.setShort("shortVal", (short) 1234);
        root.setInteger("intVal", 42);
        root.setLong("longVal", 1234567890123456789L);
        root.setFloat("floatVal", 1.5f);
        root.setDouble("doubleVal", 2.25d);
        root.setString("stringVal", "hello");
        root.setByteArray("bytesVal", new byte[] { 1, -1, 127 });
        root.setIntArray("intsVal", new int[] { 7, -8, Integer.MAX_VALUE });

        JsonObject json = AeNbtJson.toJson(root);
        assertNotNull(json);
        assertEquals(
            "compound",
            json.get("type")
                .getAsString());
        JsonObject value = json.getAsJsonObject("value");

        assertTag(value.getAsJsonObject("byteVal"), "byte", -5);
        assertTag(value.getAsJsonObject("shortVal"), "short", 1234);
        assertTag(value.getAsJsonObject("intVal"), "int", 42);
        assertEquals(
            "long",
            value.getAsJsonObject("longVal")
                .get("type")
                .getAsString());
        assertEquals(
            1234567890123456789L,
            value.getAsJsonObject("longVal")
                .get("value")
                .getAsLong());
        assertEquals(
            "float",
            value.getAsJsonObject("floatVal")
                .get("type")
                .getAsString());
        assertEquals(
            1.5f,
            value.getAsJsonObject("floatVal")
                .get("value")
                .getAsFloat(),
            0.0f);
        assertEquals(
            "double",
            value.getAsJsonObject("doubleVal")
                .get("type")
                .getAsString());
        assertEquals(
            2.25d,
            value.getAsJsonObject("doubleVal")
                .get("value")
                .getAsDouble(),
            0.0d);
        assertTag(value.getAsJsonObject("stringVal"), "string", "hello");

        JsonObject bytesTag = value.getAsJsonObject("bytesVal");
        assertEquals(
            "byte[]",
            bytesTag.get("type")
                .getAsString());
        JsonArray bytes = bytesTag.getAsJsonArray("value");
        assertEquals(3, bytes.size());
        assertEquals(
            1,
            bytes.get(0)
                .getAsInt());
        assertEquals(
            -1,
            bytes.get(1)
                .getAsInt());
        assertEquals(
            127,
            bytes.get(2)
                .getAsInt());

        JsonObject intsTag = value.getAsJsonObject("intsVal");
        assertEquals(
            "int[]",
            intsTag.get("type")
                .getAsString());
        JsonArray ints = intsTag.getAsJsonArray("value");
        assertEquals(3, ints.size());
        assertEquals(
            7,
            ints.get(0)
                .getAsInt());
        assertEquals(
            -8,
            ints.get(1)
                .getAsInt());
        assertEquals(
            Integer.MAX_VALUE,
            ints.get(2)
                .getAsInt());
    }

    private static void assertTag(JsonObject tag, String type, int expected) {
        assertEquals(
            type,
            tag.get("type")
                .getAsString());
        assertEquals(
            expected,
            tag.getAsJsonObject()
                .get("value")
                .getAsInt());
    }

    private static void assertTag(JsonObject tag, String type, String expected) {
        assertEquals(
            type,
            tag.get("type")
                .getAsString());
        assertEquals(
            expected,
            tag.get("value")
                .getAsString());
    }

    @Test
    public void convertsNestedCompoundsAndLists() {
        NBTTagCompound root = new NBTTagCompound();
        NBTTagCompound nested = new NBTTagCompound();
        nested.setBoolean("flag", true);
        nested.setString("name", "x");
        root.setTag("zNested", nested);

        NBTTagList intList = new NBTTagList();
        intList.appendTag(new NBTTagInt(1));
        intList.appendTag(new NBTTagInt(2));
        root.setTag("aInts", intList);

        NBTTagList byteList = new NBTTagList();
        byteList.appendTag(new NBTTagByte((byte) 3));
        root.setTag("bytes", byteList);

        NBTTagList compoundList = new NBTTagList();
        NBTTagCompound item = new NBTTagCompound();
        item.setInteger("id", 5);
        compoundList.appendTag(item);
        root.setTag("items", compoundList);

        NBTTagList emptyList = new NBTTagList();
        root.setTag("empty", emptyList);

        JsonObject value = AeNbtJson.toJson(root)
            .getAsJsonObject("value");
        // Keys are emitted sorted for deterministic JSON text.
        List<String> keys = new ArrayList<String>();
        for (Map.Entry<String, JsonElement> entry : value.entrySet()) {
            keys.add(entry.getKey());
        }
        assertEquals("[aInts, bytes, empty, items, zNested]", keys.toString());

        JsonObject nestedJson = value.getAsJsonObject("zNested");
        assertEquals(
            "compound",
            nestedJson.get("type")
                .getAsString());
        JsonObject nestedValue = nestedJson.getAsJsonObject("value");
        assertEquals(
            "byte",
            nestedValue.getAsJsonObject("flag")
                .get("type")
                .getAsString());
        assertEquals(
            1,
            nestedValue.getAsJsonObject("flag")
                .get("value")
                .getAsInt());
        assertEquals(
            "x",
            nestedValue.getAsJsonObject("name")
                .get("value")
                .getAsString());

        JsonObject intsJson = value.getAsJsonObject("aInts");
        assertEquals(
            "list",
            intsJson.get("type")
                .getAsString());
        assertEquals(
            "int",
            intsJson.get("elementType")
                .getAsString());
        JsonArray ints = intsJson.getAsJsonArray("value");
        assertEquals(2, ints.size());
        assertEquals(
            "int",
            ints.get(0)
                .getAsJsonObject()
                .get("type")
                .getAsString());
        assertEquals(
            1,
            ints.get(0)
                .getAsJsonObject()
                .get("value")
                .getAsInt());
        assertEquals(
            2,
            ints.get(1)
                .getAsJsonObject()
                .get("value")
                .getAsInt());

        JsonObject bytesJson = value.getAsJsonObject("bytes");
        assertEquals(
            "byte",
            bytesJson.get("elementType")
                .getAsString());
        assertEquals(
            3,
            bytesJson.getAsJsonArray("value")
                .get(0)
                .getAsJsonObject()
                .get("value")
                .getAsByte());

        JsonObject itemsJson = value.getAsJsonObject("items");
        assertEquals(
            "compound",
            itemsJson.get("elementType")
                .getAsString());
        JsonObject firstItem = itemsJson.getAsJsonArray("value")
            .get(0)
            .getAsJsonObject();
        assertEquals(
            "compound",
            firstItem.get("type")
                .getAsString());
        assertEquals(
            5,
            firstItem.getAsJsonObject("value")
                .getAsJsonObject("id")
                .get("value")
                .getAsInt());

        JsonObject emptyJson = value.getAsJsonObject("empty");
        assertEquals(
            "list",
            emptyJson.get("type")
                .getAsString());
        assertEquals(
            "end",
            emptyJson.get("elementType")
                .getAsString());
        assertEquals(
            0,
            emptyJson.getAsJsonArray("value")
                .size());
    }

    @Test
    public void canonicalJsonSortsKeysAndEscapesStrings() {
        JsonObject obj = new JsonObject();
        obj.addProperty("b", 2);
        obj.addProperty("a", 1);
        JsonArray array = new JsonArray();
        array.add(new JsonPrimitive(true));
        array.add(new JsonPrimitive(false));
        obj.add("z", array);
        assertEquals("{\"a\":1,\"b\":2,\"z\":[true,false]}", AeNbtJson.canonicalJson(obj));

        JsonObject escaped = new JsonObject();
        escaped.addProperty("s", "a\"b\n\t\\\u0001");
        assertEquals("{\"s\":\"a\\\"b\\n\\t\\\\\\u0001\"}", AeNbtJson.canonicalJson(escaped));
    }

    @Test
    public void digestIsStableAndKeyOrderIndependent() {
        NBTTagCompound first = new NBTTagCompound();
        first.setString("a", "x");
        first.setInteger("b", 5);
        first.setTag("c", compoundWithValue(true));

        NBTTagCompound second = new NBTTagCompound();
        second.setString("a", "x");
        second.setInteger("b", 5);
        second.setTag("c", compoundWithValue(true));
        // Rebuild in a different insertion order.
        NBTTagCompound reordered = new NBTTagCompound();
        reordered.setTag("c", compoundWithValue(true));
        reordered.setInteger("b", 5);
        reordered.setString("a", "x");

        String digest = AeNbtJson.digest(first);
        assertNotNull(digest);
        assertEquals(40, digest.length());
        assertTrue(digest.matches("[0-9a-f]{40}"));
        assertEquals(digest, AeNbtJson.digest(second));
        assertEquals(digest, AeNbtJson.digest(reordered));

        NBTTagCompound different = new NBTTagCompound();
        different.setString("a", "y");
        different.setInteger("b", 5);
        assertNotEquals(digest, AeNbtJson.digest(different));
    }

    private static NBTTagCompound compoundWithValue(boolean flag) {
        NBTTagCompound tag = new NBTTagCompound();
        tag.setBoolean("flag", flag);
        return tag;
    }

    @Test
    public void emptyCompoundDigestMatchesCanonicalSha1() {
        JsonObject json = AeNbtJson.toJson(new NBTTagCompound());
        assertNotNull(json);
        assertEquals("{\"type\":\"compound\",\"value\":{}}", AeNbtJson.canonicalJson(json));
        assertEquals("9386402d29d7eda792c23d253637fd727da64921", AeNbtJson.digest(new NBTTagCompound()));
    }

    @Test
    public void nullTagProducesNullJsonAndEmptyDigest() {
        assertNull(AeNbtJson.toJson(null));
        assertEquals("", AeNbtJson.digest((NBTTagCompound) null));
        assertEquals("", AeNbtJson.digest((JsonObject) null));
    }

    @Test
    public void nbtWithEmptyStringStillRoundTrips() {
        NBTTagCompound tag = new NBTTagCompound();
        tag.setString("empty", "");
        JsonObject json = AeNbtJson.toJson(tag);
        assertFalse(
            json.getAsJsonObject("value")
                .getAsJsonObject("empty")
                .get("value")
                .isJsonNull());
        assertEquals(
            "",
            json.getAsJsonObject("value")
                .getAsJsonObject("empty")
                .get("value")
                .getAsString());
    }
}
