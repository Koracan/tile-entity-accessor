package com.koracan.tea.ae;

import net.minecraft.nbt.NBTTagCompound;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;
import com.koracan.tea.mc.NbtJson;

public final class AeNbtJson {

    private AeNbtJson() {}

    public static JsonObject toJson(NBTTagCompound tag) {
        return tag == null ? null : NbtJson.toJson(tag);
    }

    public static String digest(NBTTagCompound tag) {
        return tag == null ? "" : NbtJson.digest(toJson(tag));
    }

    public static String digest(JsonObject typedJson) {
        return typedJson == null ? "" : NbtJson.digest(typedJson);
    }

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
