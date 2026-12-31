package com.koracan.tea.rpc;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;
import com.koracan.tea.model.ErrorCodes;

public final class Params {

    private final JsonObject object;
    private final String prefix;

    public Params(JsonObject object) {
        this(object == null ? new JsonObject() : object, "");
    }

    private Params(JsonObject object, String prefix) {
        this.object = object == null ? new JsonObject() : object;
        this.prefix = prefix;
    }

    public static Params of(JsonObject object) {
        return new Params(object);
    }

    public static Params empty() {
        return new Params(new JsonObject());
    }

    public JsonObject raw() {
        return object;
    }

    private String path(String name) {
        return prefix.isEmpty() ? name : prefix + "." + name;
    }

    public boolean has(String name) {
        return object.has(name) && !object.get(name)
            .isJsonNull();
    }

    private JsonElement requiredElement(String name) {
        if (!has(name)) throw missing(path(name));
        return object.get(name);
    }

    private JsonElement optionalElement(String name) {
        return has(name) ? object.get(name) : null;
    }

    public JsonElement requireElement(String name) {
        return requiredElement(name);
    }

    public JsonElement optionalElement(String name, JsonElement defaultValue) {
        JsonElement value = optionalElement(name);
        return value == null ? defaultValue : value;
    }

    public Params requireObject(String name) {
        String path = path(name);
        return new Params(asObject(requiredElement(name), path), path);
    }

    public Params optionalObject(String name) {
        JsonElement value = optionalElement(name);
        if (value == null) return null;
        String path = path(name);
        return new Params(asObject(value, path), path);
    }

    public String requireString(String name) {
        return asString(requiredElement(name), path(name));
    }

    public String requireNonEmptyString(String name) {
        String path = path(name);
        String value = asString(requiredElement(name), path);
        if (value.isEmpty()) throw invalid(path, "must not be empty");
        return value;
    }

    public String optionalString(String name) {
        JsonElement value = optionalElement(name);
        return value == null ? null : asString(value, path(name));
    }

    public String optionalString(String name, String defaultValue) {
        String value = optionalString(name);
        return value == null ? defaultValue : value;
    }

    public String optionalNonEmptyString(String name) {
        JsonElement value = optionalElement(name);
        if (value == null) return null;
        String path = path(name);
        String result = asString(value, path);
        if (result.isEmpty()) throw invalid(path, "must not be empty");
        return result;
    }

    public int requireInt(String name) {
        return asInt(requiredElement(name), path(name));
    }

    public Integer optionalInt(String name) {
        JsonElement value = optionalElement(name);
        return value == null ? null : Integer.valueOf(asInt(value, path(name)));
    }

    public int optionalInt(String name, int defaultValue) {
        Integer value = optionalInt(name);
        return value == null ? defaultValue : value.intValue();
    }

    public long requireLong(String name) {
        return asLong(requiredElement(name), path(name));
    }

    public Long optionalLong(String name) {
        JsonElement value = optionalElement(name);
        return value == null ? null : Long.valueOf(asLong(value, path(name)));
    }

    public long optionalLong(String name, long defaultValue) {
        Long value = optionalLong(name);
        return value == null ? defaultValue : value.longValue();
    }

    public boolean requireBoolean(String name) {
        return asBoolean(requiredElement(name), path(name));
    }

    public Boolean optionalBoolean(String name) {
        JsonElement value = optionalElement(name);
        return value == null ? null : Boolean.valueOf(asBoolean(value, path(name)));
    }

    public boolean optionalBoolean(String name, boolean defaultValue) {
        Boolean value = optionalBoolean(name);
        return value == null ? defaultValue : value.booleanValue();
    }

    public JsonArray requireArray(String name) {
        return asArray(requiredElement(name), path(name));
    }

    public JsonArray optionalArray(String name) {
        JsonElement value = optionalElement(name);
        return value == null ? null : asArray(value, path(name));
    }

    public int[] requireIntArray(String name, int length) {
        return intArray(name, length);
    }

    public int[] requireIntArray(String name) {
        return intArray(name, -1);
    }

    public int[] optionalIntArray(String name, int length) {
        if (!has(name)) return null;
        return intArray(name, length);
    }

    private int[] intArray(String name, int length) {
        String path = path(name);
        JsonArray array = asArray(requiredElement(name), path);
        if (length >= 0 && array.size() != length) {
            throw invalid(path, "must be an array of " + length + " integers");
        }
        int[] out = new int[array.size()];
        for (int i = 0; i < array.size(); i++) {
            out[i] = asInt(array.get(i), path + "[" + i + "]");
        }
        return out;
    }

    public List<Integer> requireIntList(String name) {
        return intList(requiredElement(name), path(name));
    }

    public List<Integer> optionalIntList(String name) {
        JsonElement value = optionalElement(name);
        return value == null ? null : intList(value, path(name));
    }

    private static List<Integer> intList(JsonElement element, String path) {
        JsonArray array = asArray(element, path);
        List<Integer> out = new ArrayList<Integer>(array.size());
        for (int i = 0; i < array.size(); i++) {
            out.add(Integer.valueOf(asInt(array.get(i), path + "[" + i + "]")));
        }
        return out;
    }

    public List<String> requireStringList(String name) {
        return stringList(requiredElement(name), path(name));
    }

    public List<String> optionalStringList(String name) {
        JsonElement value = optionalElement(name);
        return value == null ? null : stringList(value, path(name));
    }

    private static List<String> stringList(JsonElement element, String path) {
        JsonArray array = asArray(element, path);
        List<String> out = new ArrayList<String>(array.size());
        for (int i = 0; i < array.size(); i++) {
            out.add(asString(array.get(i), path + "[" + i + "]"));
        }
        return out;
    }

    public List<Params> requireObjectList(String name) {
        return objectList(requiredElement(name), path(name));
    }

    public List<Params> optionalObjectList(String name) {
        JsonElement value = optionalElement(name);
        return value == null ? null : objectList(value, path(name));
    }

    private static List<Params> objectList(JsonElement element, String path) {
        JsonArray array = asArray(element, path);
        List<Params> out = new ArrayList<Params>(array.size());
        for (int i = 0; i < array.size(); i++) {
            String itemPath = path + "[" + i + "]";
            out.add(new Params(asObject(array.get(i), itemPath), itemPath));
        }
        return out;
    }

    public String requireChoice(String name, String... allowed) {
        String path = path(name);
        String value = requireString(name);
        if (!Arrays.asList(allowed)
            .contains(value)) {
            throw invalid(path, "must be one of " + Arrays.toString(allowed));
        }
        return value;
    }

    public String optionalChoice(String name, String defaultValue, String... allowed) {
        if (!has(name)) return defaultValue;
        return requireChoice(name, allowed);
    }

    public <E extends Enum<E>> E requireEnum(String name, Class<E> type) {
        String path = path(name);
        String value = requireString(name);
        for (E constant : type.getEnumConstants()) {
            if (constant.name()
                .equals(value)) return constant;
        }
        throw invalid(path, "must be one of " + Arrays.toString(type.getEnumConstants()));
    }

    public <E extends Enum<E>> E optionalEnum(String name, E defaultValue) {
        if (!has(name)) return defaultValue;
        @SuppressWarnings("unchecked")
        Class<E> type = (Class<E>) defaultValue.getDeclaringClass();
        return requireEnum(name, type);
    }

    public long requireNumberOrMax(String name, long maxValue) {
        String path = path(name);
        JsonElement element = requiredElement(name);
        if (!element.isJsonPrimitive()) {
            throw invalid(path, "must be a positive integer or \"max\"");
        }
        JsonPrimitive primitive = element.getAsJsonPrimitive();
        if (primitive.isString()) {
            if ("max".equals(primitive.getAsString())) return maxValue;
            throw invalid(path, "must be a positive integer or \"max\"");
        }
        if (!primitive.isNumber()) {
            throw invalid(path, "must be a positive integer or \"max\"");
        }
        long value = asLong(element, path);
        if (value <= 0) throw invalid(path, "must be a positive integer or \"max\"");
        return value;
    }

    public long optionalNumberOrMax(String name, long maxValue) {
        return optionalNumberOrMax(name, maxValue, maxValue);
    }

    public long optionalNumberOrMax(String name, long defaultValue, long maxValue) {
        if (!has(name)) return defaultValue;
        return requireNumberOrMax(name, maxValue);
    }

    private static JsonObject asObject(JsonElement element, String path) {
        if (!element.isJsonObject()) throw invalid(path, "must be an object");
        return element.getAsJsonObject();
    }

    private static JsonArray asArray(JsonElement element, String path) {
        if (!element.isJsonArray()) throw invalid(path, "must be an array");
        return element.getAsJsonArray();
    }

    private static String asString(JsonElement element, String path) {
        if (!element.isJsonPrimitive() || !element.getAsJsonPrimitive()
            .isString()) {
            throw invalid(path, "must be a string");
        }
        return element.getAsString();
    }

    private static int asInt(JsonElement element, String path) {
        if (!element.isJsonPrimitive() || !element.getAsJsonPrimitive()
            .isNumber()) {
            throw invalid(path, "must be an integer");
        }
        try {
            return new BigDecimal(
                element.getAsJsonPrimitive()
                    .getAsString()).intValueExact();
        } catch (NumberFormatException ex) {
            throw invalid(path, "must be an integer");
        } catch (ArithmeticException ex) {
            throw invalid(path, "must be an integer");
        }
    }

    private static long asLong(JsonElement element, String path) {
        if (!element.isJsonPrimitive() || !element.getAsJsonPrimitive()
            .isNumber()) {
            throw invalid(path, "must be an integer");
        }
        try {
            return new BigDecimal(
                element.getAsJsonPrimitive()
                    .getAsString()).longValueExact();
        } catch (NumberFormatException ex) {
            throw invalid(path, "must be an integer");
        } catch (ArithmeticException ex) {
            throw invalid(path, "must be an integer");
        }
    }

    private static boolean asBoolean(JsonElement element, String path) {
        if (!element.isJsonPrimitive() || !element.getAsJsonPrimitive()
            .isBoolean()) {
            throw invalid(path, "must be a boolean");
        }
        return element.getAsBoolean();
    }

    private static RpcException missing(String path) {
        return ErrorCodes.invalidParams("missing required parameter '" + path + "'");
    }

    private static RpcException invalid(String path, String message) {
        return ErrorCodes.invalidParams("parameter '" + path + "' " + message);
    }
}
