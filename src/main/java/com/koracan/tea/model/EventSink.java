package com.koracan.tea.model;

import com.google.gson.JsonObject;

/** Sink for server-side events. Implementations must be called on the server tick thread. */
public interface EventSink {

    /** Publish an event. handles are the affected container/machine handles (may be empty). */
    void publish(String type, JsonObject data, String... handles);
}
