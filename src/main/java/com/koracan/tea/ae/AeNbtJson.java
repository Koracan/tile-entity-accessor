package com.koracan.tea.ae;

import net.minecraft.nbt.NBTTagCompound;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;
import com.koracan.tea.mc.NbtJson;

/**
 * AE package aliases for the canonical typed NBT JSON/digest helpers in {@link NbtJson}. Delegating keeps item NBT
 * digests identical between AE storage resources and world container resources.
 */
public final class AeNbtJson {

    private AeNbtJson() {}

    /** Converts a compound tag to its typed JSON form, or null when the tag is null. */
    public static JsonObject toJson(NBTTagCompound tag) {
        return tag == null ? null : NbtJson.toJson(tag);
    }

    /** SHA-1 hex of canonical JSON for a typed NBT tag, or empty string when tag is null. */
    public static String digest(NBTTagCompound tag) {
        return tag == null ? "" : NbtJson.digest(toJson(tag));
    }

    /** SHA-1 hex of canonical JSON for an already converted typed NBT JSON object. */
    public static String digest(JsonObject typedJson) {
        return typedJson == null ? "" : NbtJson.digest(typedJson);
    }

    /** Renders JSON deterministically: compact, object keys sorted recursively, same format as NbtJson. */
    public static String canonicalJson(JsonElement element) {
        if (element == null || element.isJsonNull()) return "null";
        if (element.isJsonObject()) return NbtJson.canonicalJson(element.getAsJsonObject());
        StringBuilder sb = new StringBuilder();
        writeCanonical(element, sb);
        return sb.toString();
    }

    private static void writeCanonical(JsonElement element, StringBuilder sb) {
        if (element == null || element.isJsonNull()) {
            sb.append("null");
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
            } else {
                sb.append(
                    primitive.getAsNumber()
                        .toString());
            }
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
}
