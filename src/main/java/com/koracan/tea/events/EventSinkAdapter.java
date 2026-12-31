package com.koracan.tea.events;

import com.google.gson.JsonObject;
import com.koracan.tea.model.EventSink;

public final class EventSinkAdapter implements EventSink {

    private final EventLog log;

    public EventSinkAdapter(EventLog log) {
        if (log == null) throw new NullPointerException("log");
        this.log = log;
    }

    @Override
    public void publish(String type, JsonObject data, String... handles) {
        log.publish(type, EventPayloads.normalize(data), handles);
    }
}
