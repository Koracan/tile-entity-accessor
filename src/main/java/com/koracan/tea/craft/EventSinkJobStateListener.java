package com.koracan.tea.craft;

import com.google.gson.JsonObject;
import com.koracan.tea.model.EventSink;

final class EventSinkJobStateListener implements JobStateListener {

    private final EventSink events;

    EventSinkJobStateListener(EventSink events) {
        this.events = events;
    }

    @Override
    public void onJobState(String jobId, String state, String item, int count, String error) {
        if (events == null) return;
        JsonObject data = new JsonObject();
        data.addProperty("jobId", jobId);
        data.addProperty("state", state);
        data.addProperty("item", item);
        data.addProperty("count", count);
        if (error != null && !error.isEmpty()) data.addProperty("error", error);
        events.publish("job.state", data);
    }
}
