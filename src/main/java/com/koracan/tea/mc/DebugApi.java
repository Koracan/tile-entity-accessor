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
import com.koracan.tea.rpc.Params;
import com.koracan.tea.rpc.RpcContext;
import com.koracan.tea.rpc.RpcException;
import com.koracan.tea.rpc.RpcMethod;

public final class DebugApi implements ApiModule {

    public static final class CommandRequest {

        public final String command;

        CommandRequest(String command) {
            this.command = command;
        }
    }

    public static final class CommandResult {

        public final String command;
        public final int result;
        public final List<String> lines;

        CommandResult(String command, int result, List<String> lines) {
            this.command = command;
            this.result = result;
            this.lines = lines;
        }
    }

    public static final class StopResult {
    }

    private final TeaSettings settings;

    public DebugApi(TeaSettings settings) {
        this.settings = settings == null ? TeaSettings.defaults() : settings;
    }

    @Override
    public void register(ApiRegistry registry) {
        registry.register("debug.command", new RpcMethod<CommandRequest, CommandResult>() {

            @Override
            public CommandRequest parse(Params params) {
                requireEnabled();
                return new CommandRequest(requireCommand(params));
            }

            @Override
            public CommandResult invoke(CommandRequest request, RpcContext ctx) {
                return executeCommand(request.command);
            }

            @Override
            public JsonElement encode(CommandResult result) {
                JsonArray output = new JsonArray();
                for (String line : result.lines) output.add(new JsonPrimitive(line));
                JsonObject out = new JsonObject();
                out.addProperty("command", result.command);
                out.addProperty("result", result.result);
                out.add("lines", output);
                return out;
            }
        });
        registry.register("debug.stop", new RpcMethod<Void, StopResult>() {

            @Override
            public Void parse(Params params) {
                requireEnabled();
                return null;
            }

            @Override
            public StopResult invoke(Void request, RpcContext ctx) {
                MinecraftServer server = MinecraftServer.getServer();
                if (server == null) {
                    throw new RpcException(ErrorCodes.BAD_STATE, "Server is not running");
                }
                server.initiateShutdown();
                return new StopResult();
            }

            @Override
            public JsonElement encode(StopResult result) {
                JsonObject out = new JsonObject();
                out.addProperty("stopping", true);
                return out;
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

    private static String requireCommand(Params params) {
        String command = params.requireString("command")
            .trim();
        while (command.startsWith("/")) {
            command = command.substring(1)
                .trim();
        }
        if (command.isEmpty()) throw ErrorCodes.invalidParams("Parameter 'command' must not be empty");
        if (!command.startsWith("tea debug") && !command.startsWith("teadebug")) {
            throw ErrorCodes
                .invalidParams("Only 'tea debug ...' and 'teadebug ...' commands are allowed through debug.command");
        }
        return command;
    }

    private static CommandResult executeCommand(String command) {
        MinecraftServer server = MinecraftServer.getServer();
        if (server == null) {
            throw new RpcException(ErrorCodes.BAD_STATE, "Server is not running");
        }
        ICommandManager manager = server.getCommandManager();
        List<String> lines = new ArrayList<String>();
        ICommandSender sender = new CapturingSender(server, lines);
        int result = manager.executeCommand(sender, command);
        return new CommandResult(command, result, lines);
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
