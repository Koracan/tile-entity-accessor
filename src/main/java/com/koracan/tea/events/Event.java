package com.koracan.tea.events;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

public final class Event {

    public final long seq;
    public final String type;
    public final long tick;
    public final List<String> handles;
    public final Map<String, Object> data;

    public Event(long seq, String type, long tick, List<String> handles, Map<String, Object> data) {
        this.seq = seq;
        this.type = type == null ? "" : type;
        this.tick = tick;
        List<String> handleCopy = new ArrayList<String>();
        if (handles != null) {
            for (String handle : handles) {
                if (handle != null) handleCopy.add(handle);
            }
        }
        this.handles = Collections.unmodifiableList(handleCopy);
        this.data = data == null ? Collections.<String, Object>emptyMap() : copyMap(data);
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

    private static Map<String, Object> copyMap(Map<String, Object> source) {
        Map<String, Object> out = new LinkedHashMap<String, Object>();
        for (Map.Entry<String, Object> entry : source.entrySet()) {
            out.put(entry.getKey(), copyValue(entry.getValue()));
        }
        return Collections.unmodifiableMap(out);
    }

    private static Object copyValue(Object value) {
        if (value instanceof Map) {
            Map<String, Object> out = new LinkedHashMap<String, Object>();
            for (Map.Entry<?, ?> entry : ((Map<?, ?>) value).entrySet()) {
                if (entry.getKey() == null) continue;
                out.put(String.valueOf(entry.getKey()), copyValue(entry.getValue()));
            }
            return Collections.unmodifiableMap(out);
        }
        if (value instanceof List) {
            List<Object> out = new ArrayList<Object>();
            for (Object item : (List<?>) value) out.add(copyValue(item));
            return Collections.unmodifiableList(out);
        }
        return value;
    }
}
