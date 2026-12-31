package com.koracan.tea.rpc;

import java.util.function.IntSupplier;
import java.util.function.LongSupplier;

import net.minecraft.server.MinecraftServer;
import net.minecraft.world.WorldServer;

import com.google.gson.JsonObject;
import com.koracan.tea.Tags;
import com.koracan.tea.TeaSettings;

/**
 * Session level RPC methods. The game time and connection count are injected as suppliers so the module can be unit
 * tested without a running Minecraft server.
 */
public class SessionApi implements ApiModule {

    public static final int PROTOCOL_VERSION = 4;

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
        registry.register("session.info", (params, ctx) -> {
            JsonObject info = new JsonObject();
            info.addProperty("modVersion", Tags.VERSION);
            info.addProperty("protocolVersion", PROTOCOL_VERSION);
            info.addProperty("port", settings.port);
            info.addProperty("gameTime", gameTime.getAsLong());
            info.addProperty("connections", connectionCount.getAsInt());
            return info;
        });
    }

    /**
     * Returns the total world time of the first world, or 0 when there is no running server. Suitable for passing as
     * the gameTime supplier.
     */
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
