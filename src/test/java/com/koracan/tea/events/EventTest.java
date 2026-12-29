package com.koracan.tea.events;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.util.Arrays;
import java.util.Collections;

import org.junit.Test;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;

public class EventTest {

    @Test
    public void toJsonContainsAllProtocolFields() {
        JsonObject data = new JsonObject();
        data.addProperty("handle", "m-1");
        data.add("state", new JsonObject());
        Event event = new Event(7L, "machine.state", 1234L, Arrays.asList("m-1", "c-2"), data);

        JsonObject json = event.toJson();
        assertEquals(
            7L,
            json.get("seq")
                .getAsLong());
        assertEquals(
            "machine.state",
            json.get("type")
                .getAsString());
        assertEquals(
            1234L,
            json.get("tick")
                .getAsLong());
        JsonArray handles = json.getAsJsonArray("handles");
        assertEquals(2, handles.size());
        assertEquals(
            "m-1",
            handles.get(0)
                .getAsString());
        assertEquals(
            "c-2",
            handles.get(1)
                .getAsString());
        assertEquals(data, json.getAsJsonObject("data"));
    }

    @Test
    public void handlesAndDataAreDefensivelyCopied() {
        JsonObject data = new JsonObject();
        data.addProperty("value", 1);
        Event event = new Event(1L, "t", 0L, new java.util.ArrayList<>(Collections.singletonList("a")), data);

        data.addProperty("value", 2);
        assertEquals(
            1,
            event.data.get("value")
                .getAsInt());

        JsonObject out = event.toJson();
        out.getAsJsonObject("data")
            .addProperty("value", 3);
        assertEquals(
            1,
            event.data.get("value")
                .getAsInt());
        assertEquals(
            1,
            event.toJson()
                .getAsJsonObject("data")
                .get("value")
                .getAsInt());
    }

    @Test
    public void nullHandlesAndDataBecomeEmpty() {
        Event event = new Event(1L, "t", 0L, null, null);
        assertTrue(event.handles.isEmpty());
        assertEquals(
            0,
            event.data.entrySet()
                .size());
        JsonObject json = event.toJson();
        assertEquals(
            0,
            json.getAsJsonArray("handles")
                .size());
        assertEquals(
            0,
            json.getAsJsonObject("data")
                .entrySet()
                .size());
    }

    @Test
    public void nestedJsonIsCopied() {
        JsonObject nested = new JsonObject();
        nested.addProperty("a", "x");
        Event event = new Event(1L, "t", 0L, Collections.<String>emptyList(), dataWithArray(nested));
        nested.addProperty("a", "changed");
        assertEquals(
            "x",
            event.data.getAsJsonObject("inner")
                .get("a")
                .getAsString());
        assertEquals(
            2,
            event.data.getAsJsonArray("list")
                .size());
    }

    private static JsonObject dataWithArray(JsonObject inner) {
        JsonObject data = new JsonObject();
        data.add("inner", inner);
        JsonArray list = new JsonArray();
        list.add(new JsonPrimitive("one"));
        list.add(new JsonPrimitive(2));
        data.add("list", list);
        return data;
    }

    @Test
    public void equalityAndHashCodeUseAllFields() {
        JsonObject data = new JsonObject();
        data.addProperty("k", 1);
        Event a = new Event(1L, "t", 5L, Collections.singletonList("h"), data);
        Event b = new Event(1L, "t", 5L, Collections.singletonList("h"), data);
        Event c = new Event(2L, "t", 5L, Collections.singletonList("h"), data);
        assertEquals(a, b);
        assertEquals(a.hashCode(), b.hashCode());
        assertFalse(a.equals(c));
    }
}
