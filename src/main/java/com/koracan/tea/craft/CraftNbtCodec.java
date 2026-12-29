package com.koracan.tea.craft;

import java.lang.reflect.Field;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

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

/**
 * Small self-contained typed NBT &lt;-&gt; JSON codec used by the craft package (independent of the mc package so
 * craft can be built and unit tested in isolation). Every tag is represented as {"type":...,"value":...}.
 */
final class CraftNbtCodec {

    private static final Field TAG_LIST_FIELD = findField(NBTTagList.class, "tagList");

    private CraftNbtCodec() {}

    static JsonObject toJson(NBTTagCompound compound) {
        if (compound == null) return null;
        return encode(compound).getAsJsonObject();
    }

    static NBTTagCompound fromJson(JsonObject json) {
        if (json == null) return null;
        NBTBase base = decode(json);
        if (base instanceof NBTTagCompound) return (NBTTagCompound) base;
        return null;
    }

    static String digest(JsonObject json) {
        if (json == null) return "";
        String canonical = canonicalJson(json);
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-1");
            byte[] hash = md.digest(canonical.getBytes(StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder(hash.length * 2);
            for (byte b : hash) {
                sb.append(Character.forDigit((b >>> 4) & 0xF, 16));
                sb.append(Character.forDigit(b & 0xF, 16));
            }
            return sb.toString();
        } catch (Exception e) {
            throw new IllegalStateException("SHA-1 unavailable", e);
        }
    }

    @SuppressWarnings("unchecked")
    private static JsonObject encode(NBTBase base) {
        JsonObject o = new JsonObject();
        if (base instanceof NBTTagCompound) {
            NBTTagCompound c = (NBTTagCompound) base;
            o.addProperty("type", "compound");
            JsonObject value = new JsonObject();
            List<String> keys = new ArrayList<String>((Set<String>) c.func_150296_c());
            Collections.sort(keys);
            for (String key : keys) {
                NBTBase child = c.getTag(key);
                if (child != null) value.add(key, encode(child));
            }
            o.add("value", value);
        } else if (base instanceof NBTTagList) {
            NBTTagList list = (NBTTagList) base;
            o.addProperty("type", "list");
            JsonArray arr = new JsonArray();
            for (NBTBase child : listElements(list)) {
                if (child != null) arr.add(encode(child));
            }
            o.add("value", arr);
        } else if (base instanceof NBTTagByte) {
            o.addProperty("type", "byte");
            o.addProperty("value", ((NBTTagByte) base).func_150290_f());
        } else if (base instanceof NBTTagShort) {
            o.addProperty("type", "short");
            o.addProperty("value", ((NBTTagShort) base).func_150289_e());
        } else if (base instanceof NBTTagInt) {
            o.addProperty("type", "int");
            o.addProperty("value", ((NBTTagInt) base).func_150287_d());
        } else if (base instanceof NBTTagLong) {
            o.addProperty("type", "long");
            o.addProperty("value", ((NBTTagLong) base).func_150291_c());
        } else if (base instanceof NBTTagFloat) {
            o.addProperty("type", "float");
            o.add("value", floatJson(((NBTTagFloat) base).func_150288_h()));
        } else if (base instanceof NBTTagDouble) {
            o.addProperty("type", "double");
            o.add("value", doubleJson(((NBTTagDouble) base).func_150286_g()));
        } else if (base instanceof NBTTagString) {
            o.addProperty("type", "string");
            o.addProperty("value", ((NBTTagString) base).func_150285_a_());
        } else if (base instanceof NBTTagByteArray) {
            o.addProperty("type", "byte[]");
            o.addProperty(
                "value",
                Base64.getEncoder()
                    .encodeToString(((NBTTagByteArray) base).func_150292_c()));
        } else if (base instanceof NBTTagIntArray) {
            o.addProperty("type", "int[]");
            JsonArray arr = new JsonArray();
            for (int v : ((NBTTagIntArray) base).func_150302_c()) arr.add(new JsonPrimitive(v));
            o.add("value", arr);
        } else {
            o.addProperty("type", "unknown");
            o.addProperty("value", base.toString());
        }
        return o;
    }

    private static JsonElement floatJson(float f) {
        if (Float.isNaN(f)) return new JsonPrimitive("NaN");
        if (Float.isInfinite(f)) return new JsonPrimitive(f > 0 ? "Infinity" : "-Infinity");
        return new JsonPrimitive(f);
    }

    private static JsonElement doubleJson(double d) {
        if (Double.isNaN(d)) return new JsonPrimitive("NaN");
        if (Double.isInfinite(d)) return new JsonPrimitive(d > 0 ? "Infinity" : "-Infinity");
        return new JsonPrimitive(d);
    }

    private static NBTBase decode(JsonObject o) {
        if (o == null) return null;
        String type = o.has("type") && o.get("type")
            .isJsonPrimitive() ? o.get("type")
                .getAsString() : "";
        JsonElement value = o.get("value");
        if ("compound".equals(type)) {
            NBTTagCompound c = new NBTTagCompound();
            if (value != null && value.isJsonObject()) {
                for (Map.Entry<String, JsonElement> e : value.getAsJsonObject()
                    .entrySet()) {
                    NBTBase child = decode(
                        e.getValue()
                            .getAsJsonObject());
                    if (child != null) c.setTag(e.getKey(), child);
                }
            }
            return c;
        }
        if ("list".equals(type)) {
            NBTTagList list = new NBTTagList();
            if (value != null && value.isJsonArray()) {
                for (JsonElement e : value.getAsJsonArray()) {
                    if (e != null && e.isJsonObject()) list.appendTag(decode(e.getAsJsonObject()));
                }
            }
            return list;
        }
        if (value == null) return null;
        if ("byte".equals(type)) return new NBTTagByte((byte) value.getAsInt());
        if ("short".equals(type)) return new NBTTagShort((short) value.getAsInt());
        if ("int".equals(type)) return new NBTTagInt(value.getAsInt());
        if ("long".equals(type)) return new NBTTagLong(value.getAsLong());
        if ("float".equals(type)) return new NBTTagFloat(parseFloat(value));
        if ("double".equals(type)) return new NBTTagDouble(parseDouble(value));
        if ("string".equals(type)) return new NBTTagString(value.getAsString());
        if ("byte[]".equals(type)) return new NBTTagByteArray(
            Base64.getDecoder()
                .decode(value.getAsString()));
        if ("int[]".equals(type)) {
            JsonArray arr = value.getAsJsonArray();
            int[] ints = new int[arr.size()];
            for (int i = 0; i < arr.size(); i++) ints[i] = arr.get(i)
                .getAsInt();
            return new NBTTagIntArray(ints);
        }
        return null;
    }

    private static float parseFloat(JsonElement v) {
        if (v.isJsonPrimitive() && v.getAsJsonPrimitive()
            .isString()) {
            String s = v.getAsString();
            if ("NaN".equals(s)) return Float.NaN;
            if ("Infinity".equals(s)) return Float.POSITIVE_INFINITY;
            if ("-Infinity".equals(s)) return Float.NEGATIVE_INFINITY;
        }
        return v.getAsFloat();
    }

    private static double parseDouble(JsonElement v) {
        if (v.isJsonPrimitive() && v.getAsJsonPrimitive()
            .isString()) {
            String s = v.getAsString();
            if ("NaN".equals(s)) return Double.NaN;
            if ("Infinity".equals(s)) return Double.POSITIVE_INFINITY;
            if ("-Infinity".equals(s)) return Double.NEGATIVE_INFINITY;
        }
        return v.getAsDouble();
    }

    private static Field findField(Class<?> clazz, String name) {
        try {
            Field f = clazz.getDeclaredField(name);
            f.setAccessible(true);
            return f;
        } catch (Throwable t) {
            return null;
        }
    }

    @SuppressWarnings("unchecked")
    private static List<NBTBase> listElements(NBTTagList list) {
        if (TAG_LIST_FIELD == null) return Collections.emptyList();
        try {
            Object raw = TAG_LIST_FIELD.get(list);
            if (raw instanceof List) return new ArrayList<NBTBase>((List<NBTBase>) raw);
        } catch (Throwable ignored) {}
        return Collections.emptyList();
    }

    private static String canonicalJson(JsonElement e) {
        StringBuilder sb = new StringBuilder();
        writeCanonical(e, sb);
        return sb.toString();
    }

    private static void writeCanonical(JsonElement e, StringBuilder sb) {
        if (e == null || e.isJsonNull()) {
            sb.append("null");
        } else if (e.isJsonObject()) {
            TreeMap<String, JsonElement> sorted = new TreeMap<String, JsonElement>();
            for (Map.Entry<String, JsonElement> entry : e.getAsJsonObject()
                .entrySet()) {
                sorted.put(entry.getKey(), entry.getValue());
            }
            sb.append('{');
            boolean first = true;
            for (Map.Entry<String, JsonElement> entry : sorted.entrySet()) {
                if (!first) sb.append(',');
                first = false;
                writeString(entry.getKey(), sb);
                sb.append(':');
                writeCanonical(entry.getValue(), sb);
            }
            sb.append('}');
        } else if (e.isJsonArray()) {
            sb.append('[');
            boolean first = true;
            for (JsonElement child : e.getAsJsonArray()) {
                if (!first) sb.append(',');
                first = false;
                writeCanonical(child, sb);
            }
            sb.append(']');
        } else if (e.isJsonPrimitive()) {
            JsonPrimitive p = e.getAsJsonPrimitive();
            if (p.isString()) {
                writeString(p.getAsString(), sb);
            } else if (p.isBoolean()) {
                sb.append(p.getAsBoolean() ? "true" : "false");
            } else {
                sb.append(
                    p.getAsNumber()
                        .toString());
            }
        } else {
            sb.append("null");
        }
    }

    private static void writeString(String s, StringBuilder sb) {
        sb.append('"');
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == '"') {
                sb.append("\\\"");
            } else if (c == '\\') {
                sb.append("\\\\");
            } else if (c == '\n') {
                sb.append("\\n");
            } else if (c == '\r') {
                sb.append("\\r");
            } else if (c == '\t') {
                sb.append("\\t");
            } else if (c < 0x20) {
                sb.append(String.format("\\u%04x", (int) c));
            } else {
                sb.append(c);
            }
        }
        sb.append('"');
    }
}
