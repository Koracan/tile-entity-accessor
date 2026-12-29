package com.koracan.bea.chat;

import com.google.gson.JsonObject;

/** One queued player chat message as exposed by chat.next. Instances are immutable. */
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

    public JsonObject toJson() {
        JsonObject json = new JsonObject();
        json.addProperty("id", id);
        json.addProperty("seq", seq);
        json.addProperty("time", time);
        json.addProperty("tick", tick);
        JsonObject player = new JsonObject();
        player.addProperty("name", playerName);
        if (playerUuid != null) {
            player.addProperty("uuid", playerUuid);
        }
        json.add("player", player);
        if (pos != null) {
            json.add("pos", pos.toJson());
        }
        json.addProperty("text", text);
        return json;
    }
}
