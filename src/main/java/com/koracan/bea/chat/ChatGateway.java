package com.koracan.bea.chat;

/** World-side seam for the player chat bridge: online player count and broadcast. */
public interface ChatGateway {

    /** Number of players currently online on the server. */
    int onlinePlayerCount();

    /** Sends one already formatted chat line to every online player. */
    void broadcast(String line);
}
