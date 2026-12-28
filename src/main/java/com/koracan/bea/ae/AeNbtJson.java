package com.koracan.bea.ae;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

import net.minecraft.nbt.CompressedStreamTools;
import net.minecraft.nbt.NBTTagCompound;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;

/**
 * Lossless typed NBT JSON converter local to the AE package (does not depend on {@code com.koracan.bea.mc}).
 * <p>
 * Every tag is encoded as an object {@code {"type":"<type>","value":...}}. Compounds use {@code value} as a map of
 * name to nested tag object; lists additionally carry {@code elementType} so empty lists stay lossless. Primitive
 * numeric types stay JSON numbers, byte/int arrays are JSON arrays of numbers. The digest is the lowercase SHA-1 hex
 * of the canonical compact JSON with recursively sorted object keys.
 */
public final class AeNbtJson {

    private AeNbtJson() {}

    private static final String[] TYPE_NAMES = { "end", "byte", "short", "int", "long", "float", "double", "byte[]",
        "string", "list", "compound", "int[]" };

    /** Converts a compound tag to its typed JSON form, or null when the tag is null. */
    public static JsonObject toJson(NBTTagCompound tag) {
        if (tag == null) return null;
        try {
            ByteArrayOutputStream bytes = new ByteArrayOutputStream(128);
            DataOutputStream out = new DataOutputStream(bytes);
            CompressedStreamTools.write(tag, out);
            out.flush();
            DataInputStream in = new DataInputStream(new ByteArrayInputStream(bytes.toByteArray()));
            int rootType = in.readUnsignedByte();
            in.readUTF();
            if (rootType != 10) {
                throw new IllegalStateException("Expected root compound NBT tag, got type " + rootType);
            }
            return (JsonObject) readPayload(rootType, in);
        } catch (IOException e) {
            throw new IllegalStateException("Failed to encode NBT to JSON", e);
        }
    }

    /** SHA-1 hex of canonical JSON for a typed NBT tag, or empty string when tag is null. */
    public static String digest(NBTTagCompound tag) {
        JsonObject json = toJson(tag);
        return json == null ? "" : digest(json);
    }

    /** SHA-1 hex of canonical JSON for an already converted typed NBT JSON object. */
    public static String digest(JsonObject typedJson) {
        if (typedJson == null) return "";
        return sha1Hex(canonicalJson(typedJson));
    }

    /** Renders JSON deterministically: compact, object keys sorted recursively, standard string escaping. */
    public static String canonicalJson(JsonElement element) {
        StringBuilder sb = new StringBuilder();
        writeCanonical(element, sb);
        return sb.toString();
    }

    private static JsonObject readPayload(int type, DataInputStream in) throws IOException {
        switch (type) {
            case 1:
                return wrapped("byte", new JsonPrimitive(in.readByte()));
            case 2:
                return wrapped("short", new JsonPrimitive(in.readShort()));
            case 3:
                return wrapped("int", new JsonPrimitive(in.readInt()));
            case 4:
                return wrapped("long", new JsonPrimitive(in.readLong()));
            case 5:
                return wrapped("float", new JsonPrimitive(in.readFloat()));
            case 6:
                return wrapped("double", new JsonPrimitive(in.readDouble()));
            case 7: {
                int length = in.readInt();
                if (length < 0) throw new IOException("Negative byte array length: " + length);
                JsonArray array = new JsonArray();
                for (int i = 0; i < length; i++) {
                    array.add(new JsonPrimitive(in.readByte()));
                }
                return wrapped("byte[]", array);
            }
            case 8:
                return wrapped("string", new JsonPrimitive(in.readUTF()));
            case 9: {
                int elementType = in.readUnsignedByte();
                int length = in.readInt();
                if (length < 0) throw new IOException("Negative list length: " + length);
                JsonArray array = new JsonArray();
                for (int i = 0; i < length; i++) {
                    array.add(readPayload(elementType, in));
                }
                JsonObject obj = new JsonObject();
                obj.addProperty("type", "list");
                obj.addProperty("elementType", typeName(elementType));
                obj.add("value", array);
                return obj;
            }
            case 10: {
                TreeMap<String, JsonElement> entries = new TreeMap<String, JsonElement>();
                while (true) {
                    int childType = in.readUnsignedByte();
                    if (childType == 0) break;
                    String name = in.readUTF();
                    entries.put(name, readPayload(childType, in));
                }
                JsonObject value = new JsonObject();
                for (Map.Entry<String, JsonElement> e : entries.entrySet()) {
                    value.add(e.getKey(), e.getValue());
                }
                return wrapped("compound", value);
            }
            case 11: {
                int length = in.readInt();
                if (length < 0) throw new IOException("Negative int array length: " + length);
                JsonArray array = new JsonArray();
                for (int i = 0; i < length; i++) {
                    array.add(new JsonPrimitive(in.readInt()));
                }
                return wrapped("int[]", array);
            }
            default:
                throw new IOException("Unsupported NBT tag type id: " + type);
        }
    }

    private static JsonObject wrapped(String type, JsonElement value) {
        JsonObject obj = new JsonObject();
        obj.addProperty("type", type);
        obj.add("value", value);
        return obj;
    }

    private static String typeName(int id) {
        if (id >= 0 && id < TYPE_NAMES.length) return TYPE_NAMES[id];
        return "unknown(" + id + ")";
    }

    private static void writeCanonical(JsonElement element, StringBuilder sb) {
        if (element == null || element.isJsonNull()) {
            sb.append("null");
        } else if (element.isJsonObject()) {
            JsonObject obj = element.getAsJsonObject();
            List<String> keys = new ArrayList<String>(
                obj.entrySet()
                    .size());
            for (Map.Entry<String, JsonElement> entry : obj.entrySet()) {
                keys.add(entry.getKey());
            }
            Collections.sort(keys);
            sb.append('{');
            boolean first = true;
            for (String key : keys) {
                if (!first) sb.append(',');
                first = false;
                writeJsonString(key, sb);
                sb.append(':');
                writeCanonical(obj.get(key), sb);
            }
            sb.append('}');
        } else if (element.isJsonArray()) {
            JsonArray array = element.getAsJsonArray();
            sb.append('[');
            for (int i = 0; i < array.size(); i++) {
                if (i > 0) sb.append(',');
                writeCanonical(array.get(i), sb);
            }
            sb.append(']');
        } else if (element.isJsonPrimitive()) {
            JsonPrimitive primitive = element.getAsJsonPrimitive();
            if (primitive.isString()) {
                writeJsonString(primitive.getAsString(), sb);
            } else if (primitive.isBoolean()) {
                sb.append(primitive.getAsBoolean() ? "true" : "false");
            } else if (primitive.isNumber()) {
                sb.append(
                    primitive.getAsNumber()
                        .toString());
            } else {
                sb.append("null");
            }
        } else {
            sb.append("null");
        }
    }

    private static void writeJsonString(String value, StringBuilder sb) {
        sb.append('"');
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            switch (c) {
                case '"':
                    sb.append("\\\"");
                    break;
                case '\\':
                    sb.append("\\\\");
                    break;
                case '\b':
                    sb.append("\\b");
                    break;
                case '\f':
                    sb.append("\\f");
                    break;
                case '\n':
                    sb.append("\\n");
                    break;
                case '\r':
                    sb.append("\\r");
                    break;
                case '\t':
                    sb.append("\\t");
                    break;
                default:
                    if (c < 0x20) {
                        sb.append("\\u");
                        String hex = Integer.toHexString(c);
                        for (int pad = hex.length(); pad < 4; pad++) sb.append('0');
                        sb.append(hex);
                    } else {
                        sb.append(c);
                    }
                    break;
            }
        }
        sb.append('"');
    }

    private static String sha1Hex(String text) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-1");
            byte[] digest = md.digest(text.getBytes(StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder(digest.length * 2);
            for (byte b : digest) {
                int v = b & 0xff;
                if (v < 16) sb.append('0');
                sb.append(Integer.toHexString(v));
            }
            return sb.toString();
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-1 not available", e);
        }
    }
}
