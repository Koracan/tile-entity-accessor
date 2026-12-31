package com.koracan.tea;

public final class TeaSettings {

    public static final int DEFAULT_PORT = 25580;
    public static final String DEFAULT_BIND_ADDRESS = "127.0.0.1";
    public static final String DEFAULT_TOKEN = "";
    public static final boolean DEFAULT_AUDIT_LOG = true;
    public static final boolean DEFAULT_ENABLE_TEST_COMMANDS = false;
    public static final boolean DEFAULT_AGENT_CHAT_ENABLED = true;
    public static final String DEFAULT_AGENT_CHAT_REPLY_PREFIX = "[Agent]";
    public static final int DEFAULT_AGENT_CHAT_QUEUE_MAX = 64;
    public static final int DEFAULT_AGENT_CHAT_QUEUE_TTL_SECONDS = 300;
    public static final int DEFAULT_AGENT_CHAT_LEASE_TICKS = 600;
    public static final int DEFAULT_AGENT_CHAT_REPLY_CHUNK_LENGTH = 400;
    public static final int DEFAULT_AGENT_CHAT_MAX_MESSAGE_LENGTH = 512;
    public static final String DEFAULT_ITEM_PANEL_CSV = "itempanel.csv";

    public final int port;
    public final String bindAddress;
    public final String token;
    public final boolean auditLog;
    public final boolean enableTestCommands;
    public final boolean agentChatEnabled;
    public final String agentChatReplyPrefix;
    public final int agentChatQueueMax;
    public final int agentChatQueueTtlSeconds;
    public final int agentChatLeaseTicks;
    public final int agentChatReplyChunkLength;
    public final int agentChatMaxMessageLength;
    public final String itemPanelCsv;

    public TeaSettings(int port, String bindAddress, String token, boolean auditLog, boolean enableTestCommands,
        boolean agentChatEnabled, String agentChatReplyPrefix, int agentChatQueueMax, int agentChatQueueTtlSeconds,
        int agentChatLeaseTicks, int agentChatReplyChunkLength, int agentChatMaxMessageLength, String itemPanelCsv) {
        this.port = port;
        this.bindAddress = bindAddress == null ? DEFAULT_BIND_ADDRESS : bindAddress;
        this.token = token == null ? DEFAULT_TOKEN : token;
        this.auditLog = auditLog;
        this.enableTestCommands = enableTestCommands;
        this.agentChatEnabled = agentChatEnabled;
        this.agentChatReplyPrefix = agentChatReplyPrefix == null ? DEFAULT_AGENT_CHAT_REPLY_PREFIX
            : agentChatReplyPrefix;
        this.agentChatQueueMax = agentChatQueueMax;
        this.agentChatQueueTtlSeconds = agentChatQueueTtlSeconds;
        this.agentChatLeaseTicks = agentChatLeaseTicks;
        this.agentChatReplyChunkLength = agentChatReplyChunkLength;
        this.agentChatMaxMessageLength = agentChatMaxMessageLength;
        this.itemPanelCsv = itemPanelCsv == null ? "" : itemPanelCsv;
    }

    public static TeaSettings defaults() {
        return new TeaSettings(
            DEFAULT_PORT,
            DEFAULT_BIND_ADDRESS,
            DEFAULT_TOKEN,
            DEFAULT_AUDIT_LOG,
            DEFAULT_ENABLE_TEST_COMMANDS,
            DEFAULT_AGENT_CHAT_ENABLED,
            DEFAULT_AGENT_CHAT_REPLY_PREFIX,
            DEFAULT_AGENT_CHAT_QUEUE_MAX,
            DEFAULT_AGENT_CHAT_QUEUE_TTL_SECONDS,
            DEFAULT_AGENT_CHAT_LEASE_TICKS,
            DEFAULT_AGENT_CHAT_REPLY_CHUNK_LENGTH,
            DEFAULT_AGENT_CHAT_MAX_MESSAGE_LENGTH,
            DEFAULT_ITEM_PANEL_CSV);
    }
}
