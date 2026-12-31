package com.koracan.tea.core;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;
import com.koracan.tea.model.ErrorCodes;
import com.koracan.tea.rpc.RpcException;

/** Strict JSON parameter readers. Every failure is reported as JSON-RPC invalid params (-32602). */
public final class JsonParams {

    public static final int INVALID_PARAMS = ErrorCodes.INVALID_PARAMS;

    private JsonParams() {}

    public static RpcException invalid(String message) {
        return ErrorCodes.invalidParams(message);
    }

    public static boolean has(JsonObject o, String key) {
        return o != null && o.has(key)
            && !o.get(key)
                .isJsonNull();
    }

    public static JsonObject requireObject(JsonObject o, String key, String path) {
        if (!has(o, key)) throw invalid("missing required parameter '" + path + "'");
        return asObject(o.get(key), path);
    }

    public static JsonObject optionalObject(JsonObject o, String key, String path) {
        if (!has(o, key)) return null;
        return asObject(o.get(key), path);
    }

    private static JsonObject asObject(JsonElement e, String path) {
        if (!e.isJsonObject()) throw invalid("parameter '" + path + "' must be an object");
        return e.getAsJsonObject();
    }

    public static String requireString(JsonObject o, String key, String path) {
        if (!has(o, key)) throw invalid("missing required parameter '" + path + "'");
        return asString(o.get(key), path);
    }

    public static String requireNonEmptyString(JsonObject o, String key, String path) {
        String value = requireString(o, key, path);
        if (value.isEmpty()) throw invalid("parameter '" + path + "' must not be empty");
        return value;
    }

    public static String optionalString(JsonObject o, String key, String path) {
        if (!has(o, key)) return null;
        return asString(o.get(key), path);
    }

    private static String asString(JsonElement e, String path) {
        if (!e.isJsonPrimitive() || !e.getAsJsonPrimitive()
            .isString()) {
            throw invalid("parameter '" + path + "' must be a string");
        }
        return e.getAsString();
    }

    public static Integer optionalInt(JsonObject o, String key, String path) {
        if (!has(o, key)) return null;
        return Integer.valueOf(asInt(o.get(key), path));
    }

    public static int asInt(JsonElement e, String path) {
        if (!e.isJsonPrimitive() || !e.getAsJsonPrimitive()
            .isNumber()) {
            throw invalid("parameter '" + path + "' must be an integer");
        }
        JsonPrimitive primitive = e.getAsJsonPrimitive();
        try {
            double d = primitive.getAsDouble();
            int i = primitive.getAsInt();
            if (d != (double) i) throw invalid("parameter '" + path + "' must be an integer");
            return i;
        } catch (NumberFormatException ex) {
            throw invalid("parameter '" + path + "' must be an integer");
        }
    }

    public static Long optionalLong(JsonObject o, String key, String path) {
        if (!has(o, key)) return null;
        return Long.valueOf(asLong(o.get(key), path));
    }

    public static long requireLong(JsonObject o, String key, String path) {
        if (!has(o, key)) throw invalid("missing required parameter '" + path + "'");
        return asLong(o.get(key), path);
    }

    public static long asLong(JsonElement e, String path) {
        if (!e.isJsonPrimitive() || !e.getAsJsonPrimitive()
            .isNumber()) {
            throw invalid("parameter '" + path + "' must be an integer");
        }
        try {
            return new java.math.BigDecimal(
                e.getAsJsonPrimitive()
                    .getAsString()).longValueExact();
        } catch (NumberFormatException ex) {
            throw invalid("parameter '" + path + "' must be an integer");
        } catch (ArithmeticException ex) {
            throw invalid("parameter '" + path + "' must be an integer");
        }
    }

    public static boolean optionalBoolean(JsonObject o, String key, String path, boolean defaultValue) {
        if (!has(o, key)) return defaultValue;
        JsonElement e = o.get(key);
        if (!e.isJsonPrimitive() || !e.getAsJsonPrimitive()
            .isBoolean()) {
            throw invalid("parameter '" + path + "' must be a boolean");
        }
        return e.getAsBoolean();
    }

    public static int[] requireIntArray(JsonObject o, String key, String path, int length) {
        if (!has(o, key)) throw invalid("missing required parameter '" + path + "'");
        JsonElement e = o.get(key);
        if (!e.isJsonArray()) {
            throw invalid("parameter '" + path + "' must be an array of " + length + " integers");
        }
        JsonArray array = e.getAsJsonArray();
        if (array.size() != length) {
            throw invalid("parameter '" + path + "' must be an array of " + length + " integers");
        }
        int[] out = new int[length];
        for (int i = 0; i < length; i++) {
            out[i] = asInt(array.get(i), path + "[" + i + "]");
        }
        return out;
    }
}
