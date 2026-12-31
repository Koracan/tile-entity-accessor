package com.koracan.tea.events;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;

final class EventViews {

    private EventViews() {}

    static JsonObject toJson(Event event) {
        JsonObject out = new JsonObject();
        out.addProperty("seq", event.seq);
        out.addProperty("type", event.type);
        out.addProperty("tick", event.tick);
        JsonArray handles = new JsonArray();
        for (String handle : event.handles) handles.add(new JsonPrimitive(handle));
        out.add("handles", handles);
        out.add("data", EventPayloads.toJson(event.data));
        return out;
    }

    static JsonObject pollResult(EventPollResult result) {
        JsonObject out = new JsonObject();
        JsonArray events = new JsonArray();
        for (Event event : result.events) events.add(toJson(event));
        out.add("events", events);
        out.addProperty("nextSeq", result.nextSeq);
        out.addProperty("timedOut", result.timedOut);
        return out;
    }

    static JsonObject okResult() {
        JsonObject out = new JsonObject();
        out.addProperty("ok", true);
        return out;
    }
}
