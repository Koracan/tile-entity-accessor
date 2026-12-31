package com.koracan.tea.events;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.LongSupplier;

import com.koracan.tea.TeaMod;

public final class EventLog {

    public static final int DEFAULT_CAPACITY = 4096;

    public interface Listener {

        void onEvent(Event event);
    }

    private final ArrayDeque<Event> events = new ArrayDeque<Event>();
    private final int capacity;
    private final LongSupplier tick;
    private final CopyOnWriteArrayList<Listener> listeners = new CopyOnWriteArrayList<Listener>();
    private long seq = 0L;

    public EventLog(LongSupplier tick) {
        this(tick, DEFAULT_CAPACITY);
    }

    public EventLog(LongSupplier tick, int capacity) {
        this.tick = Objects.requireNonNull(tick, "tick");
        if (capacity <= 0) throw new IllegalArgumentException("capacity must be positive: " + capacity);
        this.capacity = capacity;
    }

    public long currentSeq() {
        return seq;
    }

    public long currentTick() {
        return tick.getAsLong();
    }

    public int capacity() {
        return capacity;
    }

    public void addListener(Listener listener) {
        if (listener != null) listeners.addIfAbsent(listener);
    }

    public void removeListener(Listener listener) {
        if (listener != null) listeners.remove(listener);
    }

    public void publish(String type, Map<String, Object> data, String... handles) {
        String eventType = type == null ? "" : type;
        List<String> handleList = handles == null ? Collections.<String>emptyList() : Arrays.asList(handles);
        Event event = new Event(++seq, eventType, tick.getAsLong(), handleList, EventPayloads.normalize(data));
        events.addLast(event);
        while (events.size() > capacity) events.removeFirst();
        for (Listener listener : listeners) {
            try {
                listener.onEvent(event);
            } catch (RuntimeException e) {
                TeaMod.LOG.warn("event listener failed for event seq " + event.seq + " type " + event.type, e);
            }
        }
    }

    public List<Event> poll(long afterSeqExclusive, List<String> types, List<String> handles, int limit) {
        return poll(afterSeqExclusive, new EventFilter(types, handles), limit);
    }

    List<Event> poll(long afterSeqExclusive, EventFilter filter, int limit) {
        if (limit <= 0) return Collections.emptyList();
        List<Event> out = new ArrayList<Event>(Math.min(limit, 16));
        for (Event event : events) {
            if (event.seq <= afterSeqExclusive) continue;
            if (!filter.matches(event)) continue;
            out.add(event);
            if (out.size() >= limit) break;
        }
        return out;
    }
}
