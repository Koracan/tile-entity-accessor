package com.koracan.tea.chat;

public final class ChatMessage {

    public final String id;
    public final long seq;
    public final long time;
    public final long tick;
    public final String playerName;
    public final String playerUuid;
    public final ChatPosition pos;
    public final String text;

    public ChatMessage(String id, long seq, long time, long tick, String playerName, String playerUuid,
        ChatPosition pos, String text) {
        this.id = id;
        this.seq = seq;
        this.time = time;
        this.tick = tick;
        this.playerName = playerName;
        this.playerUuid = playerUuid;
        this.pos = pos;
        this.text = text;
    }
}
