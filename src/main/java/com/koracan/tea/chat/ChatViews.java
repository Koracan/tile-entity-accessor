package com.koracan.tea.chat;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;

final class ChatViews {

    private ChatViews() {}

    static JsonObject nextResult(ChatNextResult result) {
        JsonObject json = new JsonObject();
        JsonArray messages = new JsonArray();
        for (ChatMessage message : result.messages) messages.add(messageJson(message));
        json.add("messages", messages);
        json.addProperty("timedOut", result.timedOut);
        return json;
    }

    static JsonObject messageJson(ChatMessage message) {
        JsonObject json = new JsonObject();
        json.addProperty("id", message.id);
        json.addProperty("seq", message.seq);
        json.addProperty("time", message.time);
        json.addProperty("tick", message.tick);
        JsonObject player = new JsonObject();
        player.addProperty("name", message.playerName);
        if (message.playerUuid != null) player.addProperty("uuid", message.playerUuid);
        json.add("player", player);
        if (message.pos != null) json.add("pos", positionJson(message.pos));
        json.addProperty("text", message.text);
        return json;
    }

    static JsonObject positionJson(ChatPosition position) {
        JsonObject json = new JsonObject();
        json.addProperty("dim", position.dim);
        json.addProperty("x", position.x);
        json.addProperty("y", position.y);
        json.addProperty("z", position.z);
        return json;
    }

    static JsonObject ackResult(ChatAckResult result) {
        JsonObject json = new JsonObject();
        json.addProperty("acked", result.acked);
        return json;
    }

    static JsonObject sendResult(ChatSendResult result) {
        JsonObject json = new JsonObject();
        json.addProperty("lines", result.lines);
        json.addProperty("players", result.players);
        return json;
    }
}
