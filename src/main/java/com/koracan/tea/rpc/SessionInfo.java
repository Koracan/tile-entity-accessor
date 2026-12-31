package com.koracan.tea.rpc;

public final class SessionInfo {

    public final String modVersion;
    public final int protocolVersion;
    public final int port;
    public final long gameTime;
    public final int connections;

    public SessionInfo(String modVersion, int protocolVersion, int port, long gameTime, int connections) {
        this.modVersion = modVersion;
        this.protocolVersion = protocolVersion;
        this.port = port;
        this.gameTime = gameTime;
        this.connections = connections;
    }
}
