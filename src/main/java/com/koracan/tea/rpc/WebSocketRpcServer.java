package com.koracan.tea.rpc;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Collections;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import com.koracan.tea.TeaSettings;

/**
 * Out-of-band WebSocket JSON-RPC server on {@code bindAddress:port}. It performs the HTTP/1.1 upgrade handshake
 * with bearer token authentication (Authorization header or token query parameter) and hands complete text frames to
 * the {@link RpcDispatcher}. All socket I/O happens on daemon network threads; the dispatcher moves method calls to
 * the server tick thread through the tick queue.
 */
public class WebSocketRpcServer {

    private static final Logger LOG = LogManager.getLogger("tea");
    private static final String WS_GUID = "258EAFA5-E914-47DA-95CA-C5AB0DC85B11";
    private static final int MAX_HEADER_BYTES = 16 * 1024;
    private static final int HANDSHAKE_TIMEOUT_MS = 15000;

    private final String bindAddress;
    private final int port;
    private final String token;
    private final RpcDispatcher dispatcher;

    private final AtomicBoolean running = new AtomicBoolean(false);
    private final AtomicInteger connectionCounter = new AtomicInteger(0);
    private final AtomicInteger threadCounter = new AtomicInteger(0);
    private final Map<String, WebSocketSession> sessions = new ConcurrentHashMap<>();
    private final Set<Socket> handshakeSockets = Collections.newSetFromMap(new ConcurrentHashMap<Socket, Boolean>());

    private volatile ServerSocket serverSocket;
    private volatile Thread acceptThread;
    private volatile int actualPort;

    public WebSocketRpcServer(TeaSettings settings, RpcDispatcher dispatcher) {
        if (dispatcher == null) {
            throw new NullPointerException("dispatcher");
        }
        TeaSettings effective = settings == null ? TeaSettings.defaults() : settings;
        this.bindAddress = effective.bindAddress;
        this.port = effective.port;
        this.token = effective.token == null ? "" : effective.token;
        this.dispatcher = dispatcher;
        this.actualPort = port;
    }

    /**
     * Binds the listen socket and starts accepting connections. Idempotent. Bind failure is logged and leaves the
     * server stopped rather than crashing the game.
     */
    public synchronized void start() {
        if (running.get()) {
            return;
        }
        ServerSocket socket = null;
        try {
            String host = bindAddress == null || bindAddress.trim()
                .isEmpty() ? "127.0.0.1" : bindAddress.trim();
            InetAddress address = InetAddress.getByName(host);
            socket = new ServerSocket();
            socket.setReuseAddress(true);
            socket.bind(new InetSocketAddress(address, port));
        } catch (IOException | RuntimeException e) {
            if (socket != null) {
                try {
                    socket.close();
                } catch (IOException closeFailure) {
                    LOG.debug("Failed to close TEA server socket after bind failure", closeFailure);
                }
            }
            LOG.error("Failed to bind TEA WebSocket RPC server on " + bindAddress + ":" + port + ": " + e.getMessage());
            return;
        }
        serverSocket = socket;
        actualPort = socket.getLocalPort();
        running.set(true);
        Thread thread = new Thread(this::acceptLoop, "tea-ws-accept");
        thread.setDaemon(true);
        acceptThread = thread;
        thread.start();
        LOG.info("TEA WebSocket RPC server listening on {}:{}", bindAddress, actualPort);
    }

    /**
     * Closes the listen socket and all active connections. Idempotent.
     */
    public synchronized void stop() {
        if (!running.compareAndSet(true, false)) {
            return;
        }
        ServerSocket socket = serverSocket;
        serverSocket = null;
        if (socket != null) {
            try {
                socket.close();
            } catch (IOException e) {
                LOG.debug("Failed to close TEA server socket", e);
            }
        }
        for (Socket pending : new ArrayList<>(handshakeSockets)) {
            closeQuietly(pending);
        }
        handshakeSockets.clear();
        for (WebSocketSession session : new ArrayList<>(sessions.values())) {
            session.close();
        }
        sessions.clear();
        Thread thread = acceptThread;
        acceptThread = null;
        if (thread != null && thread != Thread.currentThread()) {
            thread.interrupt();
            try {
                thread.join(2000L);
            } catch (InterruptedException e) {
                Thread.currentThread()
                    .interrupt();
            }
        }
        LOG.info("TEA WebSocket RPC server stopped");
    }

    public boolean isRunning() {
        return running.get();
    }

    /**
     * Actual bound port. Useful when constructed with port 0 (ephemeral port).
     */
    public int getPort() {
        return actualPort;
    }

    public int connectionCount() {
        return dispatcher.connectionCount();
    }

    /** Computes the RFC 6455 Sec-WebSocket-Accept value for a key. */
    static String computeAccept(String key) {
        try {
            MessageDigest sha1 = MessageDigest.getInstance("SHA-1");
            byte[] digest = sha1.digest((key + WS_GUID).getBytes(StandardCharsets.UTF_8));
            return Base64.getEncoder()
                .encodeToString(digest);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-1 not available", e);
        }
    }

    private void acceptLoop() {
        while (running.get()) {
            ServerSocket socket = serverSocket;
            if (socket == null) {
                break;
            }
            try {
                Socket client = socket.accept();
                if (!running.get()) {
                    closeQuietly(client);
                    break;
                }
                handshakeSockets.add(client);
                Thread thread = new Thread(
                    () -> handleSocket(client),
                    "tea-ws-handshake-" + threadCounter.incrementAndGet());
                thread.setDaemon(true);
                thread.start();
            } catch (IOException e) {
                if (!running.get() || socket.isClosed()) {
                    break;
                }
                LOG.warn("TEA WebSocket accept failed: " + e.getMessage());
            } catch (RuntimeException e) {
                LOG.warn("TEA WebSocket accept failed", e);
            }
        }
    }

    private void handleSocket(Socket socket) {
        try {
            socket.setTcpNoDelay(true);
            socket.setSoTimeout(HANDSHAKE_TIMEOUT_MS);
            InputStream in = socket.getInputStream();
            OutputStream out = socket.getOutputStream();

            HttpRequest request = readHttpRequest(in);
            if (request == null) {
                closeQuietly(socket);
                return;
            }
            if (!isAuthorized(request)) {
                LOG.debug("Rejected WebSocket connection: unauthorized");
                writeHttpResponse(out, 401, "Unauthorized", "WWW-Authenticate: Bearer\r\n", "Unauthorized\n");
                closeQuietly(socket);
                return;
            }
            if (!"GET".equalsIgnoreCase(request.method)) {
                writeHttpResponse(out, 405, "Method Not Allowed", "", "Method Not Allowed\n");
                closeQuietly(socket);
                return;
            }
            if (!isWebSocketUpgrade(request)) {
                writeHttpResponse(out, 400, "Bad Request", "", "Expected WebSocket upgrade\n");
                closeQuietly(socket);
                return;
            }
            String key = request.header("Sec-WebSocket-Key");
            if (key == null || key.trim()
                .isEmpty()) {
                writeHttpResponse(out, 400, "Bad Request", "", "Missing Sec-WebSocket-Key\n");
                closeQuietly(socket);
                return;
            }
            String accept = computeAccept(key.trim());
            String response = "HTTP/1.1 101 Switching Protocols\r\n" + "Upgrade: websocket\r\n"
                + "Connection: Upgrade\r\n"
                + "Sec-WebSocket-Accept: "
                + accept
                + "\r\n\r\n";
            out.write(response.getBytes(StandardCharsets.ISO_8859_1));
            out.flush();
            socket.setSoTimeout(0);

            synchronized (this) {
                if (!running.get()) {
                    closeQuietly(socket);
                    return;
                }
                String connectionId = "c" + connectionCounter.incrementAndGet();
                WebSocketSession session = new WebSocketSession(
                    socket,
                    in,
                    out,
                    connectionId,
                    dispatcher,
                    () -> sessions.remove(connectionId));
                sessions.put(connectionId, session);
                session.start();
            }
        } catch (IOException | RuntimeException e) {
            LOG.debug("TEA WebSocket handshake failed: " + e.getMessage());
            closeQuietly(socket);
        } finally {
            handshakeSockets.remove(socket);
        }
    }

    private boolean isAuthorized(HttpRequest request) {
        if (token.isEmpty()) {
            return false;
        }
        String authorization = request.header("Authorization");
        if (authorization != null) {
            String trimmed = authorization.trim();
            if (trimmed.regionMatches(true, 0, "Bearer ", 0, 7)) {
                String candidate = trimmed.substring(7)
                    .trim();
                if (constantTimeEquals(token, candidate)) {
                    return true;
                }
            }
        }
        int queryStart = request.target == null ? -1 : request.target.indexOf('?');
        if (queryStart >= 0) {
            String query = request.target.substring(queryStart + 1);
            int fragment = query.indexOf('#');
            if (fragment >= 0) {
                query = query.substring(0, fragment);
            }
            for (String pair : query.split("&")) {
                if (pair.isEmpty()) {
                    continue;
                }
                int equals = pair.indexOf('=');
                String rawName = equals >= 0 ? pair.substring(0, equals) : pair;
                String rawValue = equals >= 0 ? pair.substring(equals + 1) : "";
                String name = decodeUrlComponent(rawName);
                if (!"token".equals(name)) {
                    continue;
                }
                String value = decodeUrlComponent(rawValue);
                if (value != null && constantTimeEquals(token, value)) {
                    return true;
                }
            }
        }
        return false;
    }

    private static boolean isWebSocketUpgrade(HttpRequest request) {
        String upgrade = request.header("Upgrade");
        String connection = request.header("Connection");
        if (upgrade == null || !upgrade.trim()
            .equalsIgnoreCase("websocket")) {
            return false;
        }
        if (connection == null) {
            return false;
        }
        for (String part : connection.split(",")) {
            if (part.trim()
                .equalsIgnoreCase("upgrade")) {
                return true;
            }
        }
        return false;
    }

    private static boolean constantTimeEquals(String expected, String actual) {
        if (expected == null || actual == null) {
            return false;
        }
        return MessageDigest
            .isEqual(expected.getBytes(StandardCharsets.UTF_8), actual.getBytes(StandardCharsets.UTF_8));
    }

    private static String decodeUrlComponent(String value) {
        try {
            return URLDecoder.decode(value, "UTF-8");
        } catch (Exception e) {
            return null;
        }
    }

    private static HttpRequest readHttpRequest(InputStream in) throws IOException {
        ByteArrayOutputStream buffer = new ByteArrayOutputStream();
        int match = 0;
        while (true) {
            int b = in.read();
            if (b < 0) {
                if (buffer.size() == 0) {
                    return null;
                }
                throw new IOException("Unexpected EOF in HTTP headers");
            }
            buffer.write(b);
            if (buffer.size() > MAX_HEADER_BYTES) {
                throw new IOException("HTTP headers too large");
            }
            if (b == '\r') {
                match = (match == 0 || match == 2) ? match + 1 : 1;
            } else if (b == '\n') {
                match = (match == 1 || match == 3) ? match + 1 : 0;
            } else {
                match = 0;
            }
            if (match == 4) {
                break;
            }
        }
        String raw = new String(buffer.toByteArray(), StandardCharsets.ISO_8859_1);
        String[] lines = raw.split("\r\n");
        if (lines.length == 0 || lines[0].isEmpty()) {
            throw new IOException("Empty HTTP request");
        }
        String[] requestLine = lines[0].split(" ", 3);
        if (requestLine.length < 3) {
            throw new IOException("Malformed HTTP request line");
        }
        HttpRequest request = new HttpRequest();
        request.method = requestLine[0];
        request.target = requestLine[1];
        for (int i = 1; i < lines.length; i++) {
            String line = lines[i];
            if (line.isEmpty()) {
                continue;
            }
            int colon = line.indexOf(':');
            if (colon <= 0) {
                throw new IOException("Malformed HTTP header");
            }
            String name = line.substring(0, colon)
                .trim();
            String value = line.substring(colon + 1)
                .trim();
            String existing = request.headers.get(name);
            if (existing != null) {
                value = existing + ", " + value;
            }
            request.headers.put(name, value);
        }
        return request;
    }

    private static void writeHttpResponse(OutputStream out, int code, String reason, String extraHeaders, String body)
        throws IOException {
        byte[] bodyBytes = body.getBytes(StandardCharsets.UTF_8);
        String head = "HTTP/1.1 " + code
            + " "
            + reason
            + "\r\n"
            + "Content-Type: text/plain; charset=utf-8\r\n"
            + "Content-Length: "
            + bodyBytes.length
            + "\r\n"
            + extraHeaders
            + "Connection: close\r\n\r\n";
        out.write(head.getBytes(StandardCharsets.ISO_8859_1));
        out.write(bodyBytes);
        out.flush();
    }

    private static void closeQuietly(Socket socket) {
        if (socket != null) {
            try {
                socket.close();
            } catch (IOException e) {
                LOG.debug("Failed to close TEA WebSocket socket", e);
            }
        }
    }

    private static final class HttpRequest {

        String method;
        String target;
        final Map<String, String> headers = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);

        String header(String name) {
            return headers.get(name);
        }
    }
}
