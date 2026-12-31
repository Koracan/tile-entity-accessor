package com.koracan.tea.chat;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.function.LongSupplier;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.koracan.tea.TeaSettings;
import com.koracan.tea.core.JsonParams;
import com.koracan.tea.model.ErrorCodes;
import com.koracan.tea.rpc.ApiModule;
import com.koracan.tea.rpc.ApiRegistry;
import com.koracan.tea.rpc.RpcContext;
import com.koracan.tea.rpc.RpcException;
import com.koracan.tea.rpc.TickQueue;

/**
 * Player chat bridge: a global in-memory queue fed by {@code /teabot} and drained by the JSON-RPC
 * methods {@code chat.next}, {@code chat.ack} and {@code chat.send}. All methods and {@link #onTick()} run on the
 * server tick thread.
 */
public final class ChatService implements ApiModule {

    public static final String METHOD_NEXT = "chat.next";
    public static final String METHOD_ACK = "chat.ack";
    public static final String METHOD_SEND = "chat.send";

    private static final int INVALID_PARAMS = -32602;
    private static final int DEFAULT_TIMEOUT_TICKS = 100;
    private static final int DEFAULT_LIMIT = 8;

    private final ChatGateway gateway;
    private final LongSupplier gameTime;
    private final LongSupplier wallClock;
    private final TeaSettings settings;
    private final Map<String, StoredMessage> messages = new LinkedHashMap<>();
    private final List<Waiter> waiters = new ArrayList<>();
    private final Set<String> closeHooksInstalled = new HashSet<>();
    private long nextSeq = 0L;

    public ChatService(ChatGateway gateway, TickQueue tickQueue, LongSupplier gameTime, LongSupplier wallClock,
        TeaSettings settings) {
        this.gateway = Objects.requireNonNull(gateway, "gateway");
        this.gameTime = Objects.requireNonNull(gameTime, "gameTime");
        this.wallClock = Objects.requireNonNull(wallClock, "wallClock");
        this.settings = settings == null ? TeaSettings.defaults() : settings;
        if (tickQueue != null) tickQueue.addTickTask(this::onTick);
    }

    @Override
    public void register(ApiRegistry registry) {
        registry.register(METHOD_NEXT, this::next);
        registry.register(METHOD_ACK, this::ack);
        registry.register(METHOD_SEND, this::send);
    }

    /** Enqueues a message from a player (or the debug test hook). Returns the stored message. */
    public ChatMessage enqueue(String playerName, String playerUuid, ChatPosition pos, String text) {
        requireEnabled();
        if (playerName == null || playerName.trim()
            .isEmpty()) {
            throw new RpcException(INVALID_PARAMS, "Invalid params: player name must not be empty");
        }
        if (text == null || text.trim()
            .isEmpty()) {
            throw new RpcException(INVALID_PARAMS, "Invalid params: message must not be empty");
        }
        int maxLength = Math.max(1, settings.agentChatMaxMessageLength);
        if (text.length() > maxLength) {
            throw new RpcException(INVALID_PARAMS, "Message too long (max " + maxLength + " characters)");
        }
        long nowTick = gameTime.getAsLong();
        long nowMs = wallClock.getAsLong();
        prune(nowMs, nowTick);
        int queueMax = Math.max(1, settings.agentChatQueueMax);
        if (messages.size() >= queueMax) {
            throw new RpcException(ErrorCodes.BAD_STATE, "Agent chat queue is full (max " + queueMax + " messages)");
        }
        long seq = ++nextSeq;
        String id = "m-" + seq;
        String uuid = playerUuid == null || playerUuid.isEmpty()
            ? UUID.nameUUIDFromBytes(("tea:" + playerName).getBytes(StandardCharsets.UTF_8))
                .toString()
            : playerUuid;
        int ttlSeconds = Math.max(0, settings.agentChatQueueTtlSeconds);
        long expiresAtMs = ttlSeconds > 0 ? safeAdd(nowMs, ttlSeconds * 1000L) : Long.MAX_VALUE;
        ChatMessage message = new ChatMessage(id, seq, nowMs, nowTick, playerName, uuid, pos, text);
        messages.put(id, new StoredMessage(message, expiresAtMs));
        processWaiters(nowTick);
        return message;
    }

    /** Test hook entry used by {@code /tea debug chat}: no position and a deterministic synthetic UUID. */
    public ChatMessage enqueueTest(String playerName, String text) {
        String name = playerName == null ? "" : playerName;
        String uuid = UUID.nameUUIDFromBytes(("tea-test:" + name).getBytes(StandardCharsets.UTF_8))
            .toString();
        return enqueue(name, uuid, null, text);
    }

    /** Called once per server tick: expires TTL/leases and wakes or times out long-poll waiters. */
    public void onTick() {
        long nowTick = gameTime.getAsLong();
        long nowMs = wallClock.getAsLong();
        prune(nowMs, nowTick);
        processWaiters(nowTick);
    }

    /** chat.next {timeoutTicks?=100, limit?=8} -> {messages:[ChatMessage], timedOut:boolean}. */
    private Object next(JsonObject params, RpcContext ctx) {
        requireEnabled();
        JsonObject p = params == null ? new JsonObject() : params;
        int limit = readLimit(p);
        long timeoutTicks = readTimeoutTicks(p);
        long nowTick = gameTime.getAsLong();
        long nowMs = wallClock.getAsLong();
        prune(nowMs, nowTick);
        List<StoredMessage> available = collectAvailable(limit);
        if (!available.isEmpty()) {
            ensureCloseHook(ctx);
            lease(available, connectionId(ctx), nowTick);
            return nextResult(available, false);
        }
        if (timeoutTicks <= 0) {
            return nextResult(Collections.<StoredMessage>emptyList(), false);
        }
        ensureCloseHook(ctx);
        long deadline = safeAdd(nowTick, timeoutTicks);
        Waiter waiter = new Waiter(connectionId(ctx), limit, deadline);
        waiters.add(waiter);
        return waiter.future;
    }

    /** chat.ack {ids:[string]} -> {acked:int}. Only removes leases currently held by this connection. */
    private Object ack(JsonObject params, RpcContext ctx) {
        requireEnabled();
        JsonObject p = params == null ? new JsonObject() : params;
        List<String> ids = readRequiredIdList(p);
        long nowTick = gameTime.getAsLong();
        long nowMs = wallClock.getAsLong();
        prune(nowMs, nowTick);
        if (!waiters.isEmpty()) processWaiters(nowTick);
        String connId = connectionId(ctx);
        int acked = 0;
        for (String id : ids) {
            StoredMessage stored = messages.get(id);
            if (stored != null && stored.leaseOwner != null && stored.leaseOwner.equals(connId)) {
                messages.remove(id);
                acked++;
            }
        }
        JsonObject result = new JsonObject();
        result.addProperty("acked", acked);
        return result;
    }

    /** chat.send {text:string} -> {lines:int, players:int}. Broadcasts formatted lines to all online players. */
    private Object send(JsonObject params, RpcContext ctx) {
        requireEnabled();
        JsonObject p = params == null ? new JsonObject() : params;
        String text = JsonParams.requireString(p, "text", "text");
        List<String> lines = formatLines(text, settings.agentChatReplyPrefix, settings.agentChatReplyChunkLength);
        int players = gateway.onlinePlayerCount();
        if (players > 0) {
            for (String line : lines) {
                gateway.broadcast(line);
            }
        }
        JsonObject result = new JsonObject();
        result.addProperty("lines", lines.size());
        result.addProperty("players", players);
        return result;
    }

    /**
     * Strips section-sign formatting codes, splits on line breaks, drops blank lines and chunks each remaining line by
     * {@code chunkLength} characters, adding {@code prefix} to every chunk.
     */
    public static List<String> formatLines(String text, String prefix, int chunkLength) {
        List<String> lines = new ArrayList<>();
        if (text == null || text.isEmpty()) return lines;
        String stripped = stripFormattingCodes(text);
        String[] rawLines = stripped.split("\\r\\n|\\r|\\n", -1);
        int chunk = Math.max(1, chunkLength);
        String safePrefix = prefix == null ? "" : prefix;
        for (String rawLine : rawLines) {
            if (rawLine.trim()
                .isEmpty()) continue;
            for (int start = 0; start < rawLine.length(); start += chunk) {
                int end = Math.min(rawLine.length(), start + chunk);
                String piece = rawLine.substring(start, end);
                if (piece.isEmpty()) continue;
                lines.add(withPrefix(safePrefix, piece));
            }
        }
        return lines;
    }

    public static String stripFormattingCodes(String text) {
        if (text == null) return "";
        if (text.isEmpty()) return text;
        StringBuilder sb = new StringBuilder(text.length());
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (c == '\u00a7') {
                i++; // skip the formatting code character too
                continue;
            }
            sb.append(c);
        }
        return sb.toString();
    }

    private static String withPrefix(String prefix, String piece) {
        if (prefix == null || prefix.isEmpty()) return piece;
        return prefix + " " + piece;
    }

    private void requireEnabled() {
        if (!settings.agentChatEnabled) {
            throw new RpcException(
                ErrorCodes.UNSUPPORTED,
                "Agent chat is disabled (set agentChat.enabled=true in tea.cfg)");
        }
    }

    private static int readLimit(JsonObject params) {
        if (!JsonParams.has(params, "limit")) return DEFAULT_LIMIT;
        long limit = JsonParams.optionalLong(params, "limit", "limit");
        if (limit <= 0) throw JsonParams.invalid("parameter 'limit' must be positive");
        return limit > Integer.MAX_VALUE ? Integer.MAX_VALUE : (int) limit;
    }

    private static long readTimeoutTicks(JsonObject params) {
        if (!JsonParams.has(params, "timeoutTicks")) return DEFAULT_TIMEOUT_TICKS;
        long timeout = JsonParams.optionalLong(params, "timeoutTicks", "timeoutTicks");
        return timeout < 0 ? 0L : timeout;
    }

    private static List<String> readRequiredIdList(JsonObject params) {
        if (!JsonParams.has(params, "ids")) {
            throw JsonParams.invalid("missing required parameter 'ids'");
        }
        JsonElement element = params.get("ids");
        if (!element.isJsonArray()) {
            throw JsonParams.invalid("parameter 'ids' must be an array of strings");
        }
        JsonArray array = element.getAsJsonArray();
        List<String> ids = new ArrayList<>();
        for (int i = 0; i < array.size(); i++) {
            JsonElement item = array.get(i);
            if (item == null || !item.isJsonPrimitive()
                || !item.getAsJsonPrimitive()
                    .isString()) {
                throw JsonParams.invalid("parameter 'ids[" + i + "]' must be a string");
            }
            ids.add(item.getAsString());
        }
        return ids;
    }

    private void prune(long nowMs, long nowTick) {
        if (messages.isEmpty()) return;
        Iterator<StoredMessage> iterator = messages.values()
            .iterator();
        while (iterator.hasNext()) {
            StoredMessage stored = iterator.next();
            if (stored.expiresAtMs != Long.MAX_VALUE && nowMs >= stored.expiresAtMs) {
                iterator.remove();
                continue;
            }
            if (stored.leaseOwner != null && nowTick >= stored.leaseUntil) {
                stored.leaseOwner = null;
                stored.leaseUntil = 0L;
            }
        }
    }

    private List<StoredMessage> collectAvailable(int limit) {
        List<StoredMessage> available = new ArrayList<>();
        if (limit <= 0) return available;
        for (StoredMessage stored : messages.values()) {
            if (stored.leaseOwner == null) {
                available.add(stored);
                if (available.size() >= limit) break;
            }
        }
        return available;
    }

    private void lease(List<StoredMessage> selected, String connId, long nowTick) {
        long leaseTicks = Math.max(1, settings.agentChatLeaseTicks);
        long leaseUntil = safeAdd(nowTick, leaseTicks);
        for (StoredMessage stored : selected) {
            stored.leaseOwner = connId;
            stored.leaseUntil = leaseUntil;
        }
    }

    private void processWaiters(long nowTick) {
        if (waiters.isEmpty()) return;
        for (Waiter waiter : new ArrayList<>(waiters)) {
            if (waiter.done) continue;
            List<StoredMessage> available = collectAvailable(waiter.limit);
            if (!available.isEmpty()) {
                lease(available, waiter.connectionId, nowTick);
                complete(waiter, available, false);
            } else if (nowTick >= waiter.deadline) {
                complete(waiter, Collections.<StoredMessage>emptyList(), true);
            }
        }
    }

    private void complete(Waiter waiter, List<StoredMessage> found, boolean timedOut) {
        if (waiter.done) return;
        waiter.done = true;
        waiters.remove(waiter);
        waiter.future.complete(nextResult(found, timedOut));
    }

    private void ensureCloseHook(RpcContext ctx) {
        if (ctx == null) return;
        String connectionId = ctx.connectionId();
        if (closeHooksInstalled.add(connectionId)) {
            ctx.onClose(() -> onConnectionClosed(connectionId));
        }
    }

    private void onConnectionClosed(String connectionId) {
        closeHooksInstalled.remove(connectionId);
        for (Waiter waiter : new ArrayList<>(waiters)) {
            if (!waiter.done && connectionId.equals(waiter.connectionId)) {
                complete(waiter, Collections.<StoredMessage>emptyList(), true);
            }
        }
        boolean released = false;
        for (StoredMessage stored : messages.values()) {
            if (connectionId.equals(stored.leaseOwner)) {
                stored.leaseOwner = null;
                stored.leaseUntil = 0L;
                released = true;
            }
        }
        if (released) {
            long nowTick = gameTime.getAsLong();
            long nowMs = wallClock.getAsLong();
            prune(nowMs, nowTick);
            processWaiters(nowTick);
        }
    }

    private static String connectionId(RpcContext ctx) {
        return ctx == null ? "" : ctx.connectionId();
    }

    private static JsonObject nextResult(List<StoredMessage> found, boolean timedOut) {
        JsonObject result = new JsonObject();
        JsonArray array = new JsonArray();
        for (StoredMessage stored : found) {
            array.add(stored.message.toJson());
        }
        result.add("messages", array);
        result.addProperty("timedOut", timedOut);
        return result;
    }

    private static long safeAdd(long a, long b) {
        if (b > 0 && a > Long.MAX_VALUE - b) return Long.MAX_VALUE;
        if (b < 0 && a < Long.MIN_VALUE - b) return Long.MIN_VALUE;
        return a + b;
    }

    private static final class StoredMessage {

        final ChatMessage message;
        final long expiresAtMs;
        String leaseOwner;
        long leaseUntil;

        StoredMessage(ChatMessage message, long expiresAtMs) {
            this.message = message;
            this.expiresAtMs = expiresAtMs;
        }
    }

    private static final class Waiter {

        final String connectionId;
        final int limit;
        final long deadline;
        final CompletableFuture<Object> future = new CompletableFuture<>();
        boolean done;

        Waiter(String connectionId, int limit, long deadline) {
            this.connectionId = connectionId;
            this.limit = limit;
            this.deadline = deadline;
        }
    }
}
