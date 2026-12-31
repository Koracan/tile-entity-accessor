package com.koracan.tea.events;

import java.util.ArrayList;
import java.util.List;

public final class EventPollRequest {

    public final Long after;
    public final List<String> types;
    public final List<String> handles;
    public final int limit;
    public final long timeoutTicks;

    public EventPollRequest(Long after, List<String> types, List<String> handles, int limit, long timeoutTicks) {
        this.after = after;
        this.types = types == null ? null : new ArrayList<String>(types);
        this.handles = handles == null ? null : new ArrayList<String>(handles);
        this.limit = limit;
        this.timeoutTicks = timeoutTicks;
    }
}
