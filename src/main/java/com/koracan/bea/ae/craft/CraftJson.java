package com.koracan.bea.ae.craft;

import java.util.Map;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonNull;
import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;

/** Small deep-copy helpers for Gson trees (the bundled Gson predates JsonElement.deepCopy). */
final class CraftJson {

    private CraftJson() {}

    static JsonObject copy(JsonObject object) {
        if (object == null) return new JsonObject();
        return copyElement(object).getAsJsonObject();
    }

    static JsonElement copyElement(JsonElement element) {
        if (element == null || element.isJsonNull()) return JsonNull.INSTANCE;
        if (element.isJsonObject()) {
            JsonObject out = new JsonObject();
            for (Map.Entry<String, JsonElement> entry : element.getAsJsonObject()
                .entrySet()) {
                out.add(entry.getKey(), copyElement(entry.getValue()));
            }
            return out;
        }
        if (element.isJsonArray()) {
            JsonArray out = new JsonArray();
            for (JsonElement item : element.getAsJsonArray()) {
                out.add(copyElement(item));
            }
            return out;
        }
        JsonPrimitive primitive = element.getAsJsonPrimitive();
        if (primitive.isBoolean()) return new JsonPrimitive(primitive.getAsBoolean());
        if (primitive.isNumber()) return new JsonPrimitive(primitive.getAsNumber());
        return new JsonPrimitive(primitive.getAsString());
    }
}
