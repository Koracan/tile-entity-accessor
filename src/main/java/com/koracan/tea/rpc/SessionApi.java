package com.koracan.tea.rpc;

import java.util.function.IntSupplier;
import java.util.function.LongSupplier;

import net.minecraft.server.MinecraftServer;
import net.minecraft.world.WorldServer;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.koracan.tea.Tags;
import com.koracan.tea.TeaSettings;

public class SessionApi implements ApiModule {

    public static final int PROTOCOL_VERSION = 6;

    private final LongSupplier gameTime;
    private final IntSupplier connectionCount;
    private final TeaSettings settings;

    public SessionApi(LongSupplier gameTime, IntSupplier connectionCount, TeaSettings settings) {
        if (gameTime == null) {
            throw new NullPointerException("gameTime");
        }
        if (connectionCount == null) {
            throw new NullPointerException("connectionCount");
        }
        if (settings == null) {
            throw new NullPointerException("settings");
        }
        this.gameTime = gameTime;
        this.connectionCount = connectionCount;
        this.settings = settings;
    }

    @Override
    public void register(ApiRegistry registry) {
        registry.register("session.info", new RpcMethod<SessionInfoRequest, SessionInfo>() {

            @Override
            public SessionInfoRequest parse(Params params) {
                return new SessionInfoRequest();
            }

            @Override
            public SessionInfo invoke(SessionInfoRequest request, RpcContext ctx) {
                return new SessionInfo(
                    Tags.VERSION,
                    PROTOCOL_VERSION,
                    settings.port,
                    gameTime.getAsLong(),
                    connectionCount.getAsInt());
            }

            @Override
            public JsonElement encode(SessionInfo result) {
                JsonObject info = new JsonObject();
                info.addProperty("modVersion", result.modVersion);
                info.addProperty("protocolVersion", result.protocolVersion);
                info.addProperty("port", result.port);
                info.addProperty("gameTime", result.gameTime);
                info.addProperty("connections", result.connections);
                return info;
            }
        });
    }

    public static long currentGameTime() {
        MinecraftServer server = MinecraftServer.getServer();
        if (server == null) {
            return 0L;
        }
        WorldServer[] worlds = server.worldServers;
        if (worlds == null || worlds.length == 0 || worlds[0] == null) {
            return 0L;
        }
        return worlds[0].getTotalWorldTime();
    }
}
