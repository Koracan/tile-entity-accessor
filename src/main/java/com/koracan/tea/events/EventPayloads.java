package com.koracan.tea.events;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import com.google.gson.Gson;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonNull;
import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;
import com.koracan.tea.model.MachineState;

final class EventPayloads {

    private static final Gson GSON = new Gson();

    private EventPayloads() {}

    static Map<String, Object> normalize(Object data) {
        if (data == null) return new LinkedHashMap<String, Object>();
        Object value = normalizeValue(data);
        if (!(value instanceof Map)) return new LinkedHashMap<String, Object>();
        @SuppressWarnings("unchecked")
        Map<String, Object> map = (Map<String, Object>) value;
        return map;
    }

    private static Object normalizeValue(Object value) {
        if (value == null) return null;
        if (value instanceof JsonElement) return fromJsonElement((JsonElement) value);
        if (value instanceof MachineState) return fromJsonElement(((MachineState) value).toJson());
        if (value instanceof Map) {
            Map<String, Object> out = new LinkedHashMap<String, Object>();
            for (Map.Entry<?, ?> entry : ((Map<?, ?>) value).entrySet()) {
                if (entry.getKey() == null) continue;
                out.put(String.valueOf(entry.getKey()), normalizeValue(entry.getValue()));
            }
            return out;
        }
        if (value instanceof Iterable) {
            List<Object> out = new ArrayList<Object>();
            for (Object item : (Iterable<?>) value) out.add(normalizeValue(item));
            return out;
        }
        if (value instanceof String || value instanceof Number || value instanceof Boolean) return value;
        return fromJsonElement(GSON.toJsonTree(value));
    }

    private static Object fromJsonElement(JsonElement element) {
        if (element == null || element.isJsonNull()) return null;
        if (element.isJsonObject()) {
            Map<String, Object> out = new LinkedHashMap<String, Object>();
            for (Map.Entry<String, JsonElement> entry : element.getAsJsonObject()
                .entrySet()) {
                out.put(entry.getKey(), fromJsonElement(entry.getValue()));
            }
            return out;
        }
        if (element.isJsonArray()) {
            List<Object> out = new ArrayList<Object>();
            for (JsonElement item : element.getAsJsonArray()) out.add(fromJsonElement(item));
            return out;
        }
        JsonPrimitive primitive = element.getAsJsonPrimitive();
        if (primitive.isBoolean()) return Boolean.valueOf(primitive.getAsBoolean());
        if (primitive.isNumber()) return primitive.getAsNumber();
        return primitive.getAsString();
    }

    static JsonObject toJson(Map<String, Object> data) {
        JsonElement element = writeValue(data == null ? Collections.emptyMap() : data);
        return element != null && element.isJsonObject() ? element.getAsJsonObject() : new JsonObject();
    }

    private static JsonElement writeValue(Object value) {
        if (value == null) return JsonNull.INSTANCE;
        if (value instanceof String) return new JsonPrimitive((String) value);
        if (value instanceof Number) return new JsonPrimitive((Number) value);
        if (value instanceof Boolean) return new JsonPrimitive((Boolean) value);
        if (value instanceof CharSequence) return new JsonPrimitive(value.toString());
        if (value instanceof JsonElement) return (JsonElement) value;
        if (value instanceof MachineState) return ((MachineState) value).toJson();
        if (value instanceof Map) {
            JsonObject out = new JsonObject();
            for (Map.Entry<?, ?> entry : ((Map<?, ?>) value).entrySet()) {
                if (entry.getKey() == null) continue;
                out.add(String.valueOf(entry.getKey()), writeValue(entry.getValue()));
            }
            return out;
        }
        if (value instanceof Iterable) {
            JsonArray out = new JsonArray();
            for (Object item : (Iterable<?>) value) out.add(writeValue(item));
            return out;
        }
        return GSON.toJsonTree(value);
    }
}
