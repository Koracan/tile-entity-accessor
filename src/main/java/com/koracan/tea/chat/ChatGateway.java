package com.koracan.tea.chat;

public interface ChatGateway {

    int onlinePlayerCount();

    void broadcast(String line);
}
