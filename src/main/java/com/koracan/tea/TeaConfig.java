package com.koracan.tea;

import java.io.File;
import java.security.SecureRandom;

import net.minecraftforge.common.config.Configuration;

public class TeaConfig {

    public static int port = 25580;
    public static String bindAddress = "127.0.0.1";
    public static String token = "";
    public static boolean auditLog = true;
    public static boolean enableTestCommands = false;
    public static boolean agentChatEnabled = true;
    public static String agentChatReplyPrefix = "[Agent]";
    public static int agentChatQueueMax = 64;
    public static int agentChatQueueTtlSeconds = 300;
    public static int agentChatLeaseTicks = 600;
    public static int agentChatReplyChunkLength = 400;
    public static int agentChatMaxMessageLength = 512;
    public static String itemPanelCsv = "itempanel.csv";

    private static String randomToken() {
        byte[] bytes = new byte[24];
        new SecureRandom().nextBytes(bytes);
        StringBuilder sb = new StringBuilder();
        for (byte b : bytes) {
            sb.append(String.format("%02x", b));
        }
        return sb.toString();
    }

    public static void synchronizeConfiguration(File configFile) {
        Configuration configuration = new Configuration(configFile);
        configuration.load();

        port = configuration.getInt("port", "server", port, 1, 65535, "WebSocket JSON-RPC listen port");
        bindAddress = configuration.getString(
            "bindAddress",
            "server",
            bindAddress,
            "WebSocket JSON-RPC bind address. Keep 127.0.0.1 unless you really know what you are doing.");
        token = configuration.getString(
            "token",
            "server",
            "",
            "Bearer token required for WebSocket connections. Auto-generated when empty.");
        if (token == null || token.trim()
            .isEmpty()) {
            token = randomToken();
            configuration.get("server", "token", "")
                .set(token);
        }
        auditLog = configuration.getBoolean("auditLog", "server", auditLog, "Write an audit log of every RPC call");
        enableTestCommands = configuration
            .getBoolean("enableTestCommands", "debug", enableTestCommands, "Enable /tea debug world-setup commands");
        agentChatEnabled = configuration.getBoolean(
            "enabled",
            "agentChat",
            agentChatEnabled,
            "Enable the player chat bridge (/teabot and chat.* RPC methods)");
        agentChatReplyPrefix = configuration.getString(
            "replyPrefix",
            "agentChat",
            agentChatReplyPrefix,
            "Prefix added to every line broadcast by chat.send");
        if (agentChatReplyPrefix == null) agentChatReplyPrefix = "[Agent]";
        agentChatQueueMax = configuration.getInt(
            "queueMax",
            "agentChat",
            agentChatQueueMax,
            1,
            10000,
            "Maximum number of unacknowledged messages in the global chat queue");
        agentChatQueueTtlSeconds = configuration.getInt(
            "queueTtlSeconds",
            "agentChat",
            agentChatQueueTtlSeconds,
            0,
            86400,
            "Seconds before an unacknowledged queued message expires (0 disables expiry)");
        agentChatLeaseTicks = configuration.getInt(
            "leaseTicks",
            "agentChat",
            agentChatLeaseTicks,
            1,
            72000,
            "Ticks a message stays leased to a connection after chat.next before returning to the queue");
        agentChatReplyChunkLength = configuration.getInt(
            "replyChunkLength",
            "agentChat",
            agentChatReplyChunkLength,
            1,
            10000,
            "Maximum characters per broadcast chat chunk");
        agentChatMaxMessageLength = configuration.getInt(
            "maxMessageLength",
            "agentChat",
            agentChatMaxMessageLength,
            1,
            10000,
            "Maximum characters accepted from a player message");
        itemPanelCsv = configuration.getString(
            "itemPanelCsv",
            "itemNames",
            itemPanelCsv,
            "Path to the NEI Item Panel CSV dump, relative to the server config directory (absolute paths allowed). Empty disables localized item names.");
        if (itemPanelCsv == null) itemPanelCsv = "";

        if (configuration.hasChanged()) {
            configuration.save();
        }
    }
}
