package com.koracan.tea.chat;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

public final class ChatAckRequest {

    public final List<String> ids;

    public ChatAckRequest(List<String> ids) {
        this.ids = ids == null ? Collections.<String>emptyList()
            : Collections.unmodifiableList(new ArrayList<String>(ids));
    }
}
