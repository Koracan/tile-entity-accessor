package com.koracan.tea;

import java.io.File;
import java.security.SecureRandom;

import net.minecraftforge.common.config.Configuration;

public final class TeaConfig {

    private TeaConfig() {}

    private static String randomToken() {
        byte[] bytes = new byte[24];
        new SecureRandom().nextBytes(bytes);
        StringBuilder sb = new StringBuilder();
        for (byte b : bytes) {
            sb.append(String.format("%02x", b));
        }
        return sb.toString();
    }

    public static TeaSettings load(File configFile) {
        Configuration configuration = new Configuration(configFile);
        configuration.load();

        int port = configuration
            .getInt("port", "server", TeaSettings.DEFAULT_PORT, 1, 65535, "WebSocket JSON-RPC listen port");
        String bindAddress = configuration.getString(
            "bindAddress",
            "server",
            TeaSettings.DEFAULT_BIND_ADDRESS,
            "WebSocket JSON-RPC bind address. Keep 127.0.0.1 unless you really know what you are doing.");
        String token = configuration.getString(
            "token",
            "server",
            TeaSettings.DEFAULT_TOKEN,
            "Bearer token required for WebSocket connections. Auto-generated when empty.");
        if (token == null || token.trim()
            .isEmpty()) {
            token = randomToken();
            configuration.get("server", "token", "")
                .set(token);
        }
        boolean auditLog = configuration
            .getBoolean("auditLog", "server", TeaSettings.DEFAULT_AUDIT_LOG, "Write an audit log of every RPC call");
        boolean enableTestCommands = configuration.getBoolean(
            "enableTestCommands",
            "debug",
            TeaSettings.DEFAULT_ENABLE_TEST_COMMANDS,
            "Enable /tea debug world-setup commands");
        boolean agentChatEnabled = configuration.getBoolean(
            "enabled",
            "agentChat",
            TeaSettings.DEFAULT_AGENT_CHAT_ENABLED,
            "Enable the player chat bridge (/teabot and chat.* RPC methods)");
        String agentChatReplyPrefix = configuration.getString(
            "replyPrefix",
            "agentChat",
            TeaSettings.DEFAULT_AGENT_CHAT_REPLY_PREFIX,
            "Prefix added to every line broadcast by chat.send");
        if (agentChatReplyPrefix == null) agentChatReplyPrefix = TeaSettings.DEFAULT_AGENT_CHAT_REPLY_PREFIX;
        int agentChatQueueMax = configuration.getInt(
            "queueMax",
            "agentChat",
            TeaSettings.DEFAULT_AGENT_CHAT_QUEUE_MAX,
            1,
            10000,
            "Maximum number of unacknowledged messages in the global chat queue");
        int agentChatQueueTtlSeconds = configuration.getInt(
            "queueTtlSeconds",
            "agentChat",
            TeaSettings.DEFAULT_AGENT_CHAT_QUEUE_TTL_SECONDS,
            0,
            86400,
            "Seconds before an unacknowledged queued message expires (0 disables expiry)");
        int agentChatLeaseTicks = configuration.getInt(
            "leaseTicks",
            "agentChat",
            TeaSettings.DEFAULT_AGENT_CHAT_LEASE_TICKS,
            1,
            72000,
            "Ticks a message stays leased to a connection after chat.next before returning to the queue");
        int agentChatReplyChunkLength = configuration.getInt(
            "replyChunkLength",
            "agentChat",
            TeaSettings.DEFAULT_AGENT_CHAT_REPLY_CHUNK_LENGTH,
            1,
            10000,
            "Maximum characters per broadcast chat chunk");
        int agentChatMaxMessageLength = configuration.getInt(
            "maxMessageLength",
            "agentChat",
            TeaSettings.DEFAULT_AGENT_CHAT_MAX_MESSAGE_LENGTH,
            1,
            10000,
            "Maximum characters accepted from a player message");
        String itemPanelCsv = configuration.getString(
            "itemPanelCsv",
            "itemNames",
            TeaSettings.DEFAULT_ITEM_PANEL_CSV,
            "Path to the NEI Item Panel CSV dump, relative to the server config directory (absolute paths allowed). Empty disables localized item names.");
        if (itemPanelCsv == null) itemPanelCsv = "";

        if (configuration.hasChanged()) {
            configuration.save();
        }
        return new TeaSettings(
            port,
            bindAddress,
            token,
            auditLog,
            enableTestCommands,
            agentChatEnabled,
            agentChatReplyPrefix,
            agentChatQueueMax,
            agentChatQueueTtlSeconds,
            agentChatLeaseTicks,
            agentChatReplyChunkLength,
            agentChatMaxMessageLength,
            itemPanelCsv);
    }
}
