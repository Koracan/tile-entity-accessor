package com.koracan.tea.events;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.junit.Test;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;

public class EventTest {

    private static Map<String, Object> data() {
        Map<String, Object> data = new LinkedHashMap<String, Object>();
        data.put("value", Integer.valueOf(1));
        return data;
    }

    @Test
    public void rendersAllProtocolFields() {
        Map<String, Object> data = new LinkedHashMap<String, Object>();
        data.put("handle", "m-1");
        data.put("state", Collections.emptyMap());
        Event event = new Event(7L, "machine.state", 1234L, Arrays.asList("m-1", "c-2"), data);

        JsonObject json = EventViews.toJson(event);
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
        assertEquals(
            "m-1",
            json.getAsJsonObject("data")
                .get("handle")
                .getAsString());
        assertTrue(
            json.getAsJsonObject("data")
                .getAsJsonObject("state")
                .entrySet()
                .isEmpty());
    }

    @Test
    public void handlesAndDataAreDefensivelyCopied() {
        Map<String, Object> data = data();
        Event event = new Event(1L, "t", 0L, new ArrayList<String>(Collections.singletonList("a")), data);
        data.put("value", Integer.valueOf(2));
        assertEquals(1, event.data.get("value"));

        JsonObject out = EventViews.toJson(event);
        out.getAsJsonObject("data")
            .addProperty("value", 3);
        assertEquals(1, event.data.get("value"));
        assertEquals(
            1,
            EventViews.toJson(event)
                .getAsJsonObject("data")
                .get("value")
                .getAsInt());
    }

    @Test
    public void nullHandlesAndDataBecomeEmpty() {
        Event event = new Event(1L, "t", 0L, null, null);
        assertTrue(event.handles.isEmpty());
        assertTrue(event.data.isEmpty());
        JsonObject json = EventViews.toJson(event);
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
    public void nestedPayloadIsCopied() {
        Map<String, Object> nested = new LinkedHashMap<String, Object>();
        nested.put("a", "x");
        Map<String, Object> data = new LinkedHashMap<String, Object>();
        data.put("inner", nested);
        data.put("list", Arrays.asList("one", Integer.valueOf(2)));
        Event event = new Event(1L, "t", 0L, Collections.<String>emptyList(), data);
        nested.put("a", "changed");
        JsonObject dataJson = EventViews.toJson(event)
            .getAsJsonObject("data");
        assertEquals(
            "x",
            dataJson.getAsJsonObject("inner")
                .get("a")
                .getAsString());
        assertEquals(
            2,
            dataJson.getAsJsonArray("list")
                .size());
    }

    @Test
    public void equalityAndHashCodeUseAllFields() {
        List<String> handles = Collections.singletonList("h");
        Event a = new Event(1L, "t", 5L, handles, data());
        Event b = new Event(1L, "t", 5L, handles, data());
        Event c = new Event(2L, "t", 5L, handles, data());
        assertEquals(a, b);
        assertEquals(a.hashCode(), b.hashCode());
        assertFalse(a.equals(c));
    }
}
