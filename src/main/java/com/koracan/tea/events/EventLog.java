package com.koracan.tea.events;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.LongSupplier;

import com.google.gson.JsonObject;
import com.koracan.tea.model.EventSink;

/**
 * In-memory ring buffer of events with monotonically increasing sequence numbers. Event payloads are stored defensively
 * copied and listeners are notified synchronously after the event has been buffered. Intended to be used from the
 * server tick thread only.
 */
public final class EventLog implements EventSink {

    public static final int DEFAULT_CAPACITY = 4096;

    /** Receives events synchronously on publish. */
    public interface Listener {

        void onEvent(Event event);
    }

    private final ArrayDeque<Event> events = new ArrayDeque<>();
    private final int capacity;
    private final LongSupplier tick;
    private final CopyOnWriteArrayList<Listener> listeners = new CopyOnWriteArrayList<>();
    private long seq = 0L;

    public EventLog(LongSupplier tick) {
        this(tick, DEFAULT_CAPACITY);
    }

    public EventLog(LongSupplier tick, int capacity) {
        this.tick = Objects.requireNonNull(tick, "tick");
        if (capacity <= 0) throw new IllegalArgumentException("capacity must be positive: " + capacity);
        this.capacity = capacity;
    }

    /** Sequence number of the most recently published event (0 when nothing has been published). */
    public long currentSeq() {
        return seq;
    }

    /** Current tick from the injected clock. */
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

    @Override
    public void publish(String type, JsonObject data, String... handles) {
        String eventType = type == null ? "" : type;
        List<String> handleList = handles == null ? Collections.<String>emptyList() : Arrays.asList(handles);
        Event event = new Event(++seq, eventType, tick.getAsLong(), handleList, data);
        events.addLast(event);
        while (events.size() > capacity) {
            events.removeFirst();
        }
        for (Listener listener : listeners) {
            try {
                listener.onEvent(event);
            } catch (RuntimeException ignored) {
                // A broken listener must not prevent other listeners from seeing the event or publishing from working.
            }
        }
    }

    /**
     * Returns buffered events with seq > afterSeqExclusive matching the filter, in ascending sequence order, at most
     * limit events. Null/empty type or handle lists match everything; otherwise an event must match one entry of each
     * provided list.
     */
    public List<Event> poll(long afterSeqExclusive, List<String> types, List<String> handles, int limit) {
        return poll(afterSeqExclusive, new EventFilter(types, handles), limit);
    }

    List<Event> poll(long afterSeqExclusive, EventFilter filter, int limit) {
        if (limit <= 0) return Collections.emptyList();
        List<Event> out = new ArrayList<>(Math.min(limit, 16));
        for (Event event : events) {
            if (event.seq <= afterSeqExclusive) continue;
            if (!filter.matches(event)) continue;
            out.add(event);
            if (out.size() >= limit) break;
        }
        return out;
    }
}
