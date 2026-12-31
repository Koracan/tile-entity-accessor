package com.koracan.tea.events;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

public final class EventPollResult {

    public final List<Event> events;
    public final long nextSeq;
    public final boolean timedOut;

    public EventPollResult(List<Event> events, long nextSeq, boolean timedOut) {
        this.events = events == null ? Collections.<Event>emptyList()
            : Collections.unmodifiableList(new ArrayList<Event>(events));
        this.nextSeq = nextSeq;
        this.timedOut = timedOut;
    }
}
