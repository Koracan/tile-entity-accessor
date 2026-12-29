package com.koracan.tea.events;

import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.Set;

/**
 * Immutable filter for event types and handles. Null or empty type/handle collections match everything; otherwise an
 * event must match one of the listed types and one of the listed handles.
 */
final class EventFilter {

    static final EventFilter ALL = new EventFilter(null, null);

    private final Set<String> types;
    private final Set<String> handles;

    EventFilter(Collection<String> types, Collection<String> handles) {
        this.types = toSet(types);
        this.handles = toSet(handles);
    }

    boolean matches(Event event) {
        if (types != null && !types.contains(event.type)) return false;
        if (handles != null) {
            boolean matchedHandle = false;
            for (String handle : event.handles) {
                if (handles.contains(handle)) {
                    matchedHandle = true;
                    break;
                }
            }
            if (!matchedHandle) return false;
        }
        return true;
    }

    private static Set<String> toSet(Collection<String> values) {
        if (values == null || values.isEmpty()) return null;
        Set<String> set = new LinkedHashSet<>();
        for (String value : values) {
            if (value != null) set.add(value);
        }
        return set.isEmpty() ? null : Collections.unmodifiableSet(set);
    }
}
