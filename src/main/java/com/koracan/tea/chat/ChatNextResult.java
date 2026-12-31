package com.koracan.tea.chat;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

public final class ChatNextResult {

    public final List<ChatMessage> messages;
    public final boolean timedOut;

    public ChatNextResult(List<ChatMessage> messages, boolean timedOut) {
        this.messages = messages == null ? Collections.<ChatMessage>emptyList()
            : Collections.unmodifiableList(new ArrayList<ChatMessage>(messages));
        this.timedOut = timedOut;
    }
}
