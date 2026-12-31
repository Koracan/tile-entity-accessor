package com.koracan.tea.chat;

public final class ChatNextRequest {

    public final int limit;
    public final long timeoutTicks;

    public ChatNextRequest(int limit, long timeoutTicks) {
        this.limit = limit;
        this.timeoutTicks = timeoutTicks;
    }
}
