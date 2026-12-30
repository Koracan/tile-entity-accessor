package com.koracan.tea.mc;

import java.io.IOException;
import java.io.StringWriter;
import java.lang.reflect.Field;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import net.minecraft.nbt.NBTBase;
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

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;
import com.google.gson.stream.JsonWriter;

/**
 * Lossless, typed JSON representation of Minecraft 1.7.10 NBT tags.
 *
 * <p>
 * Every tag is encoded as a JSON object with an explicit {@code type} field so the original NBT type is always
 * preserved (a byte is never confused with an int, a list element type is kept even for empty lists):
 *
 * <pre>
 * compound      {"type":"compound","value":{"key":&lt;tag&gt;,...}}
 * list          {"type":"list","elementType":"int","value":[&lt;raw element&gt;,...]}
 * byte          {"type":"byte","value":12}
 * short         {"type":"short","value":12}
 * int           {"type":"int","value":12}
 * long          {"type":"long","value":"1234567890123"}          (decimal string keeps full 64 bit precision)
 * float/double  {"type":"float","value":1.5}                     (number; non-finite values as "NaN"/"Infinity"/"-Infinity")
 * string        {"type":"string","value":"text"}
 * byte[]        {"type":"byte[]","value":[-128,127]}             (signed bytes)
 * int[]         {"type":"int[]","value":[1,2,3]}
 * end           {"type":"end"}
 * </pre>
 *
 * <p>
 * Raw element values inside a list depend on {@code elementType}: scalars are plain JSON primitives/arrays, compound
 * elements are the compound map object (the same shape as {@code value} of a compound tag) and nested list elements
 * are the list object ({@code elementType}/{@code value}).
 */
public final class NbtJson {

    public static final String TYPE = "type";
    public static final String VALUE = "value";
    public static final String ELEMENT_TYPE = "elementType";

    public static final String TYPE_END = "end";
    public static final String TYPE_BYTE = "byte";
    public static final String TYPE_SHORT = "short";
    public static final String TYPE_INT = "int";
    public static final String TYPE_LONG = "long";
    public static final String TYPE_FLOAT = "float";
    public static final String TYPE_DOUBLE = "double";
    public static final String TYPE_BYTE_ARRAY = "byte[]";
    public static final String TYPE_STRING = "string";
    public static final String TYPE_LIST = "list";
    public static final String TYPE_COMPOUND = "compound";
    public static final String TYPE_INT_ARRAY = "int[]";

    private static final Field LIST_FIELD = findListField();
    private static final Field LIST_TYPE_FIELD = findListTypeField();

    private NbtJson() {}

    /** Encodes a compound tag as a typed JSON object (a compound wrapper). */
    public static JsonObject toJson(NBTTagCompound tag) {
        if (tag == null) throw new IllegalArgumentException("NBT compound must not be null");
        JsonObject out = new JsonObject();
        out.addProperty(TYPE, TYPE_COMPOUND);
        out.add(VALUE, encodeCompoundValue(tag));
        return out;
    }

    /** Decodes a compound wrapper produced by {@link #toJson(NBTTagCompound)} back into a fresh compound tag. */
    public static NBTTagCompound toNbt(JsonObject json) {
        if (json == null) throw new IllegalArgumentException("NBT JSON must not be null");
        String type = requireString(json, TYPE);
        if (!TYPE_COMPOUND.equals(type)) {
            throw new IllegalArgumentException("Top-level NBT JSON must be a compound, got type '" + type + "'");
        }
        return decodeCompoundValue(requireValue(json, TYPE_COMPOUND));
    }

    /** Encodes any single NBT tag (including compounds and lists) as a typed JSON tag object. */
    public static JsonObject toJsonTag(NBTBase tag) {
        if (tag == null) throw new IllegalArgumentException("NBT tag must not be null");
        int id = tag.getId() & 0xFF;
        if (id == 9) return encodeList((NBTTagList) tag);
        JsonObject out = new JsonObject();
        out.addProperty(TYPE, typeName(id));
        if (id == 0) return out;
        out.add(VALUE, encodeValue(id, tag));
        return out;
    }

    /** Decodes a typed JSON tag object produced by {@link #toJsonTag(NBTBase)}. */
    public static NBTBase toNbtTag(JsonObject json) {
        if (json == null) throw new IllegalArgumentException("NBT tag JSON must not be null");
        return decodeTagObject(json);
    }

    private static NBTBase decodeTagObject(JsonObject obj) {
        int id = typeId(requireString(obj, TYPE));
        if (id == 0) {
            throw new IllegalArgumentException("TAG_End cannot be used as a standalone NBT value");
        }
        if (id == 9) return decodeList(obj);
        return decodeValue(id, requireValue(obj, typeName(id)));
    }

    /**
     * Returns compact canonical JSON with recursively sorted object keys. Arrays keep their order.
     */
    public static String canonicalJson(JsonObject json) {
        if (json == null) throw new IllegalArgumentException("json must not be null");
        StringWriter out = new StringWriter();
        JsonWriter writer = new JsonWriter(out);
        try {
            writeCanonical(json, writer);
            writer.flush();
        } catch (IOException e) {
            throw new IllegalStateException("Failed to write canonical JSON", e);
        }
        return out.toString();
    }

    /** Lowercase hex SHA-1 digest of {@link #canonicalJson(JsonObject)} (UTF-8). */
    public static String digest(JsonObject json) {
        if (json == null) throw new IllegalArgumentException("json must not be null");
        StringWriter out = new StringWriter();
        JsonWriter writer = new JsonWriter(out);
        try {
            writeCanonical(json, writer);
            writer.flush();
        } catch (IOException e) {
            throw new IllegalStateException("Failed to write canonical JSON", e);
        }
        return sha1Hex(out.toString());
    }

    /**
     * Lowercase hex SHA-1 digest of the canonical typed JSON for a raw compound tag. Produces exactly the same bytes
     * as {@link #digest(JsonObject)} on {@link #toJson(NBTTagCompound)} without materializing the JSON object tree.
     */
    public static String digest(NBTTagCompound tag) {
        if (tag == null) throw new IllegalArgumentException("NBT compound must not be null");
        StringWriter out = new StringWriter();
        JsonWriter writer = new JsonWriter(out);
        try {
            writeCanonicalTag(tag, writer);
            writer.flush();
        } catch (IOException e) {
            throw new IllegalStateException("Failed to write canonical NBT JSON", e);
        }
        return sha1Hex(out.toString());
    }

    private static String sha1Hex(String canonical) {
        byte[] canonicalBytes = canonical.getBytes(StandardCharsets.UTF_8);
        try {
            byte[] hash = MessageDigest.getInstance("SHA-1")
                .digest(canonicalBytes);
            char[] hex = new char[hash.length * 2];
            for (int i = 0; i < hash.length; i++) {
                int v = hash[i] & 0xFF;
                hex[i * 2] = Character.forDigit(v >>> 4, 16);
                hex[i * 2 + 1] = Character.forDigit(v & 0x0F, 16);
            }
            return new String(hex);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-1 not available", e);
        }
    }

    // ---------------------------------------------------------------------
    // Direct canonical encoding (same shape as toJson + canonicalJson)
    // ---------------------------------------------------------------------

    private static void writeCanonicalTag(NBTBase tag, JsonWriter writer) throws IOException {
        int id = tag.getId() & 0xFF;
        if (id == 9) {
            writeCanonicalList((NBTTagList) tag, writer);
            return;
        }
        writer.beginObject();
        writer.name(TYPE);
        writer.value(typeName(id));
        if (id != 0) {
            writer.name(VALUE);
            writeCanonicalValue(id, tag, writer);
        }
        writer.endObject();
    }

    private static void writeCanonicalCompoundValue(NBTTagCompound tag, JsonWriter writer) throws IOException {
        writer.beginObject();
        List<String> keys = new ArrayList<String>(tag.func_150296_c());
        Collections.sort(keys);
        for (String key : keys) {
            NBTBase child = tag.getTag(key);
            if (child == null) continue;
            writer.name(key);
            writeCanonicalTag(child, writer);
        }
        writer.endObject();
    }

    private static void writeCanonicalList(NBTTagList list, JsonWriter writer) throws IOException {
        List<NBTBase> elements = listElements(list);
        int elementId;
        if (!elements.isEmpty()) {
            elementId = elements.get(0)
                .getId() & 0xFF;
            for (NBTBase child : elements) {
                if ((child.getId() & 0xFF) != elementId) {
                    throw new IllegalArgumentException("Heterogeneous NBT list cannot be encoded losslessly");
                }
            }
        } else {
            elementId = listType(list) & 0xFF;
        }
        writer.beginObject();
        writer.name(ELEMENT_TYPE);
        writer.value(typeName(elementId));
        writer.name(TYPE);
        writer.value(TYPE_LIST);
        writer.name(VALUE);
        writer.beginArray();
        for (NBTBase child : elements) {
            if (elementId == 9) {
                writeCanonicalList((NBTTagList) child, writer);
            } else if (elementId == 10) {
                writeCanonicalCompoundValue((NBTTagCompound) child, writer);
            } else {
                writeCanonicalValue(elementId, child, writer);
            }
        }
        writer.endArray();
        writer.endObject();
    }

    private static void writeCanonicalValue(int id, NBTBase tag, JsonWriter writer) throws IOException {
        switch (id) {
            case 1:
                writer.value((long) ((NBTTagByte) tag).func_150290_f());
                break;
            case 2:
                writer.value((long) ((NBTTagShort) tag).func_150289_e());
                break;
            case 3:
                writer.value((long) ((NBTTagInt) tag).func_150287_d());
                break;
            case 4:
                writer.value(Long.toString(((NBTTagLong) tag).func_150291_c()));
                break;
            case 5: {
                float value = ((NBTTagFloat) tag).func_150288_h();
                if (Float.isNaN(value)) writer.value("NaN");
                else if (value == Float.POSITIVE_INFINITY) writer.value("Infinity");
                else if (value == Float.NEGATIVE_INFINITY) writer.value("-Infinity");
                else writer.value(Float.valueOf(value));
                break;
            }
            case 6: {
                double value = ((NBTTagDouble) tag).func_150286_g();
                if (Double.isNaN(value)) writer.value("NaN");
                else if (value == Double.POSITIVE_INFINITY) writer.value("Infinity");
                else if (value == Double.NEGATIVE_INFINITY) writer.value("-Infinity");
                else writer.value(Double.valueOf(value));
                break;
            }
            case 7: {
                byte[] bytes = ((NBTTagByteArray) tag).func_150292_c();
                writer.beginArray();
                for (byte b : bytes) writer.value((long) (int) b);
                writer.endArray();
                break;
            }
            case 8:
                writer.value(((NBTTagString) tag).func_150285_a_());
                break;
            case 9:
                writeCanonicalList((NBTTagList) tag, writer);
                break;
            case 10:
                writeCanonicalCompoundValue((NBTTagCompound) tag, writer);
                break;
            case 11: {
                int[] ints = ((NBTTagIntArray) tag).func_150302_c();
                writer.beginArray();
                for (int v : ints) writer.value((long) v);
                writer.endArray();
                break;
            }
            default:
                throw new IllegalArgumentException("Unsupported NBT tag id " + id);
        }
    }

    // ---------------------------------------------------------------------
    // Encoding
    // ---------------------------------------------------------------------

    private static JsonObject encodeCompoundValue(NBTTagCompound tag) {
        JsonObject out = new JsonObject();
        List<String> keys = new ArrayList<String>(tag.func_150296_c());
        Collections.sort(keys);
        for (String key : keys) {
            out.add(key, toJsonTag(tag.getTag(key)));
        }
        return out;
    }

    private static JsonElement encodeValue(int id, NBTBase tag) {
        switch (id) {
            case 1:
                return new JsonPrimitive((int) ((NBTTagByte) tag).func_150290_f());
            case 2:
                return new JsonPrimitive((int) ((NBTTagShort) tag).func_150289_e());
            case 3:
                return new JsonPrimitive(((NBTTagInt) tag).func_150287_d());
            case 4:
                // Long is emitted as a decimal string to stay lossless in JSON consumers that use doubles.
                return new JsonPrimitive(Long.toString(((NBTTagLong) tag).func_150291_c()));
            case 5:
                return encodeFloat(((NBTTagFloat) tag).func_150288_h());
            case 6:
                return encodeDouble(((NBTTagDouble) tag).func_150286_g());
            case 7: {
                byte[] bytes = ((NBTTagByteArray) tag).func_150292_c();
                JsonArray arr = new JsonArray();
                for (byte b : bytes) arr.add(new JsonPrimitive((int) b));
                return arr;
            }
            case 8:
                return new JsonPrimitive(((NBTTagString) tag).func_150285_a_());
            case 9:
                return encodeList((NBTTagList) tag);
            case 10:
                return encodeCompoundValue((NBTTagCompound) tag);
            case 11: {
                int[] ints = ((NBTTagIntArray) tag).func_150302_c();
                JsonArray arr = new JsonArray();
                for (int v : ints) arr.add(new JsonPrimitive(v));
                return arr;
            }
            default:
                throw new IllegalArgumentException("Unsupported NBT tag id " + id);
        }
    }

    private static JsonElement encodeFloat(float value) {
        if (Float.isNaN(value)) return new JsonPrimitive("NaN");
        if (value == Float.POSITIVE_INFINITY) return new JsonPrimitive("Infinity");
        if (value == Float.NEGATIVE_INFINITY) return new JsonPrimitive("-Infinity");
        return new JsonPrimitive(Float.valueOf(value));
    }

    private static JsonElement encodeDouble(double value) {
        if (Double.isNaN(value)) return new JsonPrimitive("NaN");
        if (value == Double.POSITIVE_INFINITY) return new JsonPrimitive("Infinity");
        if (value == Double.NEGATIVE_INFINITY) return new JsonPrimitive("-Infinity");
        return new JsonPrimitive(Double.valueOf(value));
    }

    private static JsonObject encodeList(NBTTagList list) {
        List<NBTBase> elements = listElements(list);
        int elementId;
        if (!elements.isEmpty()) {
            elementId = elements.get(0)
                .getId() & 0xFF;
            for (NBTBase child : elements) {
                if ((child.getId() & 0xFF) != elementId) {
                    throw new IllegalArgumentException("Heterogeneous NBT list cannot be encoded losslessly");
                }
            }
        } else {
            elementId = listType(list) & 0xFF;
        }
        JsonArray arr = new JsonArray();
        for (NBTBase child : elements) {
            if (elementId == 9) {
                JsonObject nested = encodeList((NBTTagList) child);
                arr.add(nested);
            } else if (elementId == 10) {
                arr.add(encodeCompoundValue((NBTTagCompound) child));
            } else {
                arr.add(encodeValue(elementId, child));
            }
        }
        JsonObject out = new JsonObject();
        out.addProperty(TYPE, TYPE_LIST);
        out.addProperty(ELEMENT_TYPE, typeName(elementId));
        out.add(VALUE, arr);
        return out;
    }

    // ---------------------------------------------------------------------
    // Decoding
    // ---------------------------------------------------------------------

    private static NBTTagCompound decodeCompoundValue(JsonElement value) {
        JsonObject obj = requireObject(value, TYPE_COMPOUND);
        NBTTagCompound tag = new NBTTagCompound();
        for (java.util.Map.Entry<String, JsonElement> entry : obj.entrySet()) {
            JsonElement child = entry.getValue();
            if (child == null || !child.isJsonObject()) {
                throw new IllegalArgumentException(
                    "NBT compound entry '" + entry.getKey() + "' must be a typed tag object");
            }
            JsonObject childObj = child.getAsJsonObject();
            int childId = typeId(requireString(childObj, TYPE));
            if (childId == 0) {
                throw new IllegalArgumentException(
                    "TAG_End is not allowed as value of compound key '" + entry.getKey() + "'");
            }
            if (childId == 9) {
                tag.setTag(entry.getKey(), decodeList(childObj));
            } else {
                tag.setTag(entry.getKey(), decodeValue(childId, requireValue(childObj, typeName(childId))));
            }
        }
        return tag;
    }

    private static NBTBase decodeValue(int id, JsonElement value) {
        switch (id) {
            case 1:
                return new NBTTagByte((byte) asIntegral(value, TYPE_BYTE, Byte.MIN_VALUE, Byte.MAX_VALUE));
            case 2:
                return new NBTTagShort((short) asIntegral(value, TYPE_SHORT, Short.MIN_VALUE, Short.MAX_VALUE));
            case 3:
                return new NBTTagInt((int) asIntegral(value, TYPE_INT, Integer.MIN_VALUE, Integer.MAX_VALUE));
            case 4:
                return new NBTTagLong(asLong(value, TYPE_LONG));
            case 5:
                return new NBTTagFloat((float) asFloating(value, TYPE_FLOAT));
            case 6:
                return new NBTTagDouble(asFloating(value, TYPE_DOUBLE));
            case 7:
                return new NBTTagByteArray(asByteArray(value));
            case 8:
                return new NBTTagString(asString(value, TYPE_STRING));
            case 9:
                return decodeList(requireObject(value, TYPE_LIST));
            case 10:
                return decodeCompoundValue(value);
            case 11:
                return new NBTTagIntArray(asIntArray(value));
            default:
                throw new IllegalArgumentException("Unsupported NBT tag id " + id);
        }
    }

    private static NBTTagList decodeList(JsonObject obj) {
        String elementType = requireString(obj, ELEMENT_TYPE);
        int elementId = typeId(elementType);
        JsonElement raw = obj.get(VALUE);
        if (raw == null || !raw.isJsonArray()) {
            throw new IllegalArgumentException("NBT list '" + VALUE + "' must be a JSON array");
        }
        JsonArray arr = raw.getAsJsonArray();
        NBTTagList list = new NBTTagList();
        if (arr.size() == 0) {
            if (elementId != 0) setListType(list, (byte) elementId);
            return list;
        }
        if (elementId == 0) {
            throw new IllegalArgumentException("Non-empty NBT list cannot have elementType '" + TYPE_END + "'");
        }
        for (JsonElement element : arr) list.appendTag(decodeValue(elementId, element));
        return list;
    }

    // ---------------------------------------------------------------------
    // Scalar parsing helpers
    // ---------------------------------------------------------------------

    private static long asLong(JsonElement value, String type) {
        if (value == null || !value.isJsonPrimitive()) {
            throw new IllegalArgumentException("NBT " + type + " value must be a JSON number or string");
        }
        JsonPrimitive p = value.getAsJsonPrimitive();
        if (p.isNumber()) {
            try {
                return p.getAsLong();
            } catch (RuntimeException e) {
                throw new IllegalArgumentException("Invalid NBT " + type + " number: " + p, e);
            }
        }
        if (p.isString()) {
            try {
                return Long.parseLong(p.getAsString());
            } catch (NumberFormatException e) {
                throw new IllegalArgumentException("Invalid NBT " + type + " value: '" + p.getAsString() + "'", e);
            }
        }
        throw new IllegalArgumentException("NBT " + type + " value must be a JSON number or string");
    }

    private static long asIntegral(JsonElement value, String type, long min, long max) {
        long v = asLong(value, type);
        if (v < min || v > max) {
            throw new IllegalArgumentException(
                "NBT " + type + " value " + v + " is out of range [" + min + ", " + max + "]");
        }
        return v;
    }

    private static double asFloating(JsonElement value, String type) {
        if (value == null || !value.isJsonPrimitive()) {
            throw new IllegalArgumentException("NBT " + type + " value must be a JSON number or special string");
        }
        JsonPrimitive p = value.getAsJsonPrimitive();
        if (p.isNumber()) {
            return p.getAsDouble();
        }
        if (p.isString()) {
            String s = p.getAsString();
            if ("NaN".equals(s)) return Double.NaN;
            if ("Infinity".equals(s) || "+Infinity".equals(s)) return Double.POSITIVE_INFINITY;
            if ("-Infinity".equals(s)) return Double.NEGATIVE_INFINITY;
            try {
                return Double.parseDouble(s);
            } catch (NumberFormatException e) {
                throw new IllegalArgumentException("Invalid NBT " + type + " value: '" + s + "'", e);
            }
        }
        throw new IllegalArgumentException("NBT " + type + " value must be a JSON number or string");
    }

    private static String asString(JsonElement value, String type) {
        if (value == null || !value.isJsonPrimitive()
            || !value.getAsJsonPrimitive()
                .isString()) {
            throw new IllegalArgumentException("NBT " + type + " value must be a JSON string");
        }
        return value.getAsString();
    }

    private static byte[] asByteArray(JsonElement value) {
        if (value == null || !value.isJsonArray()) {
            throw new IllegalArgumentException("NBT " + TYPE_BYTE_ARRAY + " value must be a JSON array");
        }
        JsonArray arr = value.getAsJsonArray();
        byte[] bytes = new byte[arr.size()];
        for (int i = 0; i < bytes.length; i++) {
            bytes[i] = (byte) asIntegral(arr.get(i), TYPE_BYTE_ARRAY, Byte.MIN_VALUE, Byte.MAX_VALUE);
        }
        return bytes;
    }

    private static int[] asIntArray(JsonElement value) {
        if (value == null || !value.isJsonArray()) {
            throw new IllegalArgumentException("NBT " + TYPE_INT_ARRAY + " value must be a JSON array");
        }
        JsonArray arr = value.getAsJsonArray();
        int[] ints = new int[arr.size()];
        for (int i = 0; i < ints.length; i++) {
            ints[i] = (int) asIntegral(arr.get(i), TYPE_INT_ARRAY, Integer.MIN_VALUE, Integer.MAX_VALUE);
        }
        return ints;
    }

    private static String requireString(JsonObject obj, String field) {
        JsonElement el = obj.get(field);
        if (el == null || !el.isJsonPrimitive()
            || !el.getAsJsonPrimitive()
                .isString()) {
            throw new IllegalArgumentException("Missing or invalid string field '" + field + "'");
        }
        return el.getAsString();
    }

    private static JsonElement requireValue(JsonObject obj, String type) {
        if (!obj.has(VALUE)) throw new IllegalArgumentException("Missing '" + VALUE + "' for NBT type " + type);
        return obj.get(VALUE);
    }

    private static JsonObject requireObject(JsonElement value, String type) {
        if (value == null || !value.isJsonObject()) {
            throw new IllegalArgumentException("NBT " + type + " value must be a JSON object");
        }
        return value.getAsJsonObject();
    }

    // ---------------------------------------------------------------------
    // Type names
    // ---------------------------------------------------------------------

    private static String typeName(int id) {
        switch (id) {
            case 0:
                return TYPE_END;
            case 1:
                return TYPE_BYTE;
            case 2:
                return TYPE_SHORT;
            case 3:
                return TYPE_INT;
            case 4:
                return TYPE_LONG;
            case 5:
                return TYPE_FLOAT;
            case 6:
                return TYPE_DOUBLE;
            case 7:
                return TYPE_BYTE_ARRAY;
            case 8:
                return TYPE_STRING;
            case 9:
                return TYPE_LIST;
            case 10:
                return TYPE_COMPOUND;
            case 11:
                return TYPE_INT_ARRAY;
            default:
                throw new IllegalArgumentException("Unsupported NBT tag id " + id);
        }
    }

    private static int typeId(String name) {
        if (TYPE_END.equals(name)) return 0;
        if (TYPE_BYTE.equals(name)) return 1;
        if (TYPE_SHORT.equals(name)) return 2;
        if (TYPE_INT.equals(name)) return 3;
        if (TYPE_LONG.equals(name)) return 4;
        if (TYPE_FLOAT.equals(name)) return 5;
        if (TYPE_DOUBLE.equals(name)) return 6;
        if (TYPE_BYTE_ARRAY.equals(name)) return 7;
        if (TYPE_STRING.equals(name)) return 8;
        if (TYPE_LIST.equals(name)) return 9;
        if (TYPE_COMPOUND.equals(name)) return 10;
        if (TYPE_INT_ARRAY.equals(name)) return 11;
        throw new IllegalArgumentException("Unknown NBT type '" + name + "'");
    }

    // ---------------------------------------------------------------------
    // Canonical JSON
    // ---------------------------------------------------------------------

    private static void writeCanonical(JsonElement el, JsonWriter writer) throws IOException {
        if (el == null || el.isJsonNull()) {
            writer.nullValue();
        } else if (el.isJsonPrimitive()) {
            JsonPrimitive p = el.getAsJsonPrimitive();
            if (p.isBoolean()) {
                writer.value(p.getAsBoolean());
            } else if (p.isNumber()) {
                writer.value(p.getAsNumber());
            } else {
                writer.value(p.getAsString());
            }
        } else if (el.isJsonArray()) {
            writer.beginArray();
            for (JsonElement child : el.getAsJsonArray()) writeCanonical(child, writer);
            writer.endArray();
        } else if (el.isJsonObject()) {
            JsonObject obj = el.getAsJsonObject();
            List<String> keys = new ArrayList<String>();
            for (java.util.Map.Entry<String, JsonElement> entry : obj.entrySet()) keys.add(entry.getKey());
            Collections.sort(keys);
            writer.beginObject();
            for (String key : keys) {
                writer.name(key);
                writeCanonical(obj.get(key), writer);
            }
            writer.endObject();
        }
    }

    // ---------------------------------------------------------------------
    // NBTTagList private field access (1.7.10 has no public element accessor)
    // ---------------------------------------------------------------------

    private static Field findListField() {
        for (Field f : NBTTagList.class.getDeclaredFields()) {
            if (List.class.isAssignableFrom(f.getType())) {
                f.setAccessible(true);
                return f;
            }
        }
        throw new ExceptionInInitializerError("No java.util.List field found in NBTTagList");
    }

    private static Field findListTypeField() {
        for (Field f : NBTTagList.class.getDeclaredFields()) {
            if (f.getType() == byte.class) {
                f.setAccessible(true);
                return f;
            }
        }
        throw new ExceptionInInitializerError("No byte field found in NBTTagList");
    }

    @SuppressWarnings("unchecked")
    private static List<NBTBase> listElements(NBTTagList list) {
        try {
            List<NBTBase> elements = (List<NBTBase>) LIST_FIELD.get(list);
            return elements == null ? Collections.<NBTBase>emptyList() : elements;
        } catch (IllegalAccessException e) {
            throw new IllegalStateException("Cannot read NBTTagList elements", e);
        }
    }

    private static byte listType(NBTTagList list) {
        try {
            return LIST_TYPE_FIELD.getByte(list);
        } catch (IllegalAccessException e) {
            throw new IllegalStateException("Cannot read NBTTagList element type", e);
        }
    }

    private static void setListType(NBTTagList list, byte type) {
        try {
            LIST_TYPE_FIELD.setByte(list, type);
        } catch (IllegalAccessException e) {
            throw new IllegalStateException("Cannot write NBTTagList element type", e);
        }
    }
}
