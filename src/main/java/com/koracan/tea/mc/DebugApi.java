package com.koracan.tea.mc;

import java.util.ArrayList;
import java.util.List;

import net.minecraft.command.ICommandManager;
import net.minecraft.command.ICommandSender;
import net.minecraft.server.MinecraftServer;
import net.minecraft.util.ChatComponentText;
import net.minecraft.util.ChunkCoordinates;
import net.minecraft.util.IChatComponent;
import net.minecraft.world.World;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;
import com.koracan.tea.TeaSettings;
import com.koracan.tea.model.ErrorCodes;
import com.koracan.tea.rpc.ApiModule;
import com.koracan.tea.rpc.ApiRegistry;
import com.koracan.tea.rpc.RpcContext;
import com.koracan.tea.rpc.RpcException;
import com.koracan.tea.rpc.RpcMethod;

/**
 * Dev-only RPC bridge for the {@code /tea debug ...} and {@code /teadebug ...} world setup commands so test scripts
 * can configure a running server without holding its console stdin. Disabled unless {@code enableTestCommands=true}.
 */
public final class DebugApi implements ApiModule {

    private final TeaSettings settings;

    public DebugApi(TeaSettings settings) {
        this.settings = settings == null ? TeaSettings.defaults() : settings;
    }

    @Override
    public void register(ApiRegistry registry) {
        registry.register("debug.command", new RpcMethod() {

            @Override
            public Object invoke(JsonObject params, RpcContext ctx) {
                return handleCommand(params);
            }
        });
        registry.register("debug.stop", new RpcMethod() {

            @Override
            public Object invoke(JsonObject params, RpcContext ctx) {
                return handleStop(params);
            }
        });
    }

    private void requireEnabled() {
        if (!settings.enableTestCommands) {
            throw new RpcException(
                ErrorCodes.UNSUPPORTED,
                "Debug commands are disabled (set enableTestCommands=true in tea.cfg)");
        }
    }

    private static String requireCommand(JsonObject params) {
        if (params == null) throw new RpcException(-32602, "params object required");
        JsonElement el = params.get("command");
        if (el == null || !el.isJsonPrimitive()
            || !el.getAsJsonPrimitive()
                .isString()) {
            throw new RpcException(-32602, "Parameter 'command' must be a string");
        }
        String command = el.getAsString()
            .trim();
        while (command.startsWith("/")) command = command.substring(1)
            .trim();
        if (command.isEmpty()) throw new RpcException(-32602, "Parameter 'command' must not be empty");
        if (!command.startsWith("tea debug") && !command.startsWith("teadebug")) {
            throw new RpcException(
                -32602,
                "Only 'tea debug ...' and 'teadebug ...' commands are allowed through debug.command");
        }
        return command;
    }

    JsonObject handleCommand(JsonObject params) {
        requireEnabled();
        String command = requireCommand(params);
        MinecraftServer server = MinecraftServer.getServer();
        if (server == null) {
            throw new RpcException(ErrorCodes.BAD_STATE, "Server is not running");
        }
        ICommandManager manager = server.getCommandManager();
        final List<String> lines = new ArrayList<String>();
        ICommandSender sender = new CapturingSender(server, lines);
        int result = manager.executeCommand(sender, command);
        JsonArray output = new JsonArray();
        for (String line : lines) output.add(new JsonPrimitive(line));
        JsonObject out = new JsonObject();
        out.addProperty("command", command);
        out.addProperty("result", result);
        out.add("lines", output);
        return out;
    }

    JsonObject handleStop(JsonObject params) {
        requireEnabled();
        MinecraftServer server = MinecraftServer.getServer();
        if (server == null) {
            throw new RpcException(ErrorCodes.BAD_STATE, "Server is not running");
        }
        server.initiateShutdown();
        JsonObject out = new JsonObject();
        out.addProperty("stopping", true);
        return out;
    }

    private static final class CapturingSender implements ICommandSender {

        private final MinecraftServer server;
        private final List<String> lines;

        CapturingSender(MinecraftServer server, List<String> lines) {
            this.server = server;
            this.lines = lines;
        }

        @Override
        public String getCommandSenderName() {
            return "tea-debug-rpc";
        }

        @Override
        public IChatComponent func_145748_c_() {
            return new ChatComponentText(getCommandSenderName());
        }

        @Override
        public void addChatMessage(IChatComponent message) {
            if (message != null) lines.add(message.getUnformattedText());
        }

        @Override
        public boolean canCommandSenderUseCommand(int permissionLevel, String command) {
            return true;
        }

        @Override
        public ChunkCoordinates getPlayerCoordinates() {
            return new ChunkCoordinates(0, 64, 0);
        }

        @Override
        public World getEntityWorld() {
            return server.worldServerForDimension(0);
        }
    }
}
