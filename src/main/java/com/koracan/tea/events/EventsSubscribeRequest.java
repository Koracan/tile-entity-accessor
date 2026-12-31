package com.koracan.tea.events;

import java.util.ArrayList;
import java.util.List;

public final class EventsSubscribeRequest {

    public final List<String> types;
    public final List<String> handles;

    public EventsSubscribeRequest(List<String> types, List<String> handles) {
        this.types = types == null ? null : new ArrayList<String>(types);
        this.handles = handles == null ? null : new ArrayList<String>(handles);
    }
}
