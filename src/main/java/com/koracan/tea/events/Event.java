package com.koracan.tea.events;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Objects;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonNull;
import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;

/** Immutable record of a single server-side event in the event log. */
public final class Event {

    /** Monotonic sequence number, starting at 1. */
    public final long seq;
    /** Event type, e.g. "machine.state" or "job.state". */
    public final String type;
    /** Server game time when the event was published. */
    public final long tick;
    /** Handles of the affected containers/machines (never null, unmodifiable). */
    public final List<String> handles;
    /** Event payload (never null, defensively copied). */
    public final JsonObject data;

    public Event(long seq, String type, long tick, List<String> handles, JsonObject data) {
        this.seq = seq;
        this.type = type == null ? "" : type;
        this.tick = tick;
        List<String> handleCopy = new ArrayList<>();
        if (handles != null) {
            for (String handle : handles) {
                if (handle != null) handleCopy.add(handle);
            }
        }
        this.handles = Collections.unmodifiableList(handleCopy);
        this.data = data == null ? new JsonObject() : copyObject(data);
    }

    /** Serializes this event to the wire format {seq, type, tick, handles:[...], data:{...}}. */
    public JsonObject toJson() {
        JsonObject out = new JsonObject();
        out.addProperty("seq", seq);
        out.addProperty("type", type);
        out.addProperty("tick", tick);
        JsonArray handleArray = new JsonArray();
        for (String handle : handles) {
            handleArray.add(new JsonPrimitive(handle));
        }
        out.add("handles", handleArray);
        out.add("data", copyElement(data));
        return out;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (!(o instanceof Event)) return false;
        Event event = (Event) o;
        return seq == event.seq && tick == event.tick
            && type.equals(event.type)
            && handles.equals(event.handles)
            && data.equals(event.data);
    }

    @Override
    public int hashCode() {
        return Objects.hash(seq, type, tick, handles, data);
    }

    @Override
    public String toString() {
        return "Event{seq=" + seq + ", type=" + type + ", tick=" + tick + ", handles=" + handles + "}";
    }

    /** Deep copy of a JSON object; never returns null. */
    static JsonObject copyObject(JsonObject object) {
        if (object == null) return new JsonObject();
        return copyElement(object).getAsJsonObject();
    }

    /**
     * Deep copy of a JSON element. Implemented by hand because the bundled Gson version predates deepCopy().
     */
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
