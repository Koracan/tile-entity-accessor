package com.koracan.tea.rpc;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import java.io.IOException;
import java.io.OutputStream;
import java.net.Socket;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BooleanSupplier;

import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.koracan.tea.Tags;
import com.koracan.tea.TeaSettings;

public class WebSocketRpcServerTest {

    private static final String TOKEN = "s3cr3t-token-42";

    @Rule
    public TemporaryFolder tempFolder = new TemporaryFolder();

    private FakeTickQueue queue;
    private Path auditFile;
    private RpcDispatcher dispatcher;
    private WebSocketRpcServer server;
    private int port;

    private static TeaSettings settings(int port, String token) {
        return new TeaSettings(
            port,
            "127.0.0.1",
            token,
            true,
            false,
            true,
            "[Agent]",
            64,
            300,
            600,
            400,
            512,
            "itempanel.csv");
    }

    @Before
    public void setUp() throws Exception {
        queue = new FakeTickQueue();
        auditFile = tempFolder.getRoot()
            .toPath()
            .resolve("logs")
            .resolve("tea-audit.log");
        dispatcher = new RpcDispatcher(queue, auditFile, () -> true, ProtocolContract.permissive());
        server = new WebSocketRpcServer(settings(0, TOKEN), dispatcher);
        server.start();
        assertTrue(server.isRunning());
        port = server.getPort();
        assertTrue("ephemeral port should be assigned", port > 0);
    }

    @After
    public void tearDown() {
        if (server != null) {
            server.stop();
        }
        dispatcher.close();
    }

    private static JsonObject parse(String json) {
        return new JsonParser().parse(json)
            .getAsJsonObject();
    }

    private static String rawUpgrade(String target, String extraHeaders) {
        StringBuilder sb = new StringBuilder();
        sb.append("GET ")
            .append(target)
            .append(" HTTP/1.1\r\n");
        sb.append("Host: 127.0.0.1\r\n");
        sb.append("Upgrade: websocket\r\n");
        sb.append("Connection: Upgrade\r\n");
        sb.append("Sec-WebSocket-Key: ")
            .append(TestWsClient.RFC_KEY)
            .append("\r\n");
        sb.append("Sec-WebSocket-Version: 13\r\n");
        if (extraHeaders != null) {
            sb.append(extraHeaders);
        }
        sb.append("\r\n");
        return sb.toString();
    }

    private static void waitFor(BooleanSupplier condition, long timeoutMs) throws InterruptedException {
        long deadline = System.currentTimeMillis() + timeoutMs;
        while (!condition.getAsBoolean()) {
            if (System.currentTimeMillis() > deadline) {
                fail("Timed out waiting for condition");
            }
            Thread.sleep(10L);
        }
    }

    private TestWsClient connectAuthorized() throws IOException {
        return TestWsClient.open(port, rawUpgrade("/", "Authorization: Bearer " + TOKEN + "\r\n"));
    }

    private void expectRequestResponse(TestWsClient client, String request, int expectedId) throws Exception {
        client.sendText(request);
        assertTrue(queue.awaitPendingAtLeast(1, 5000));
        queue.runTick();
        JsonObject response = parse(client.readText(5000));
        assertEquals(
            expectedId,
            response.get("id")
                .getAsInt());
    }

    @Test
    public void handshakeWithBearerHeaderAndJsonRpcRoundTrip() throws Exception {
        dispatcher.register("echo", (params, ctx) -> params);
        try (TestWsClient client = connectAuthorized()) {
            assertEquals(101, client.status);
            assertEquals(TestWsClient.RFC_ACCEPT, client.header("Sec-WebSocket-Accept"));
            assertEquals(
                "websocket",
                client.header("Upgrade")
                    .toLowerCase());
            waitFor(() -> server.connectionCount() == 1, 5000);

            client.sendText("{\"jsonrpc\":\"2.0\",\"id\":1,\"method\":\"echo\",\"params\":{\"x\":1}}");
            assertTrue(queue.awaitPendingAtLeast(1, 5000));
            queue.runTick();
            JsonObject response = parse(client.readText(5000));
            assertEquals(
                "2.0",
                response.get("jsonrpc")
                    .getAsString());
            assertEquals(
                1,
                response.get("id")
                    .getAsInt());
            assertEquals(
                1,
                response.getAsJsonObject("result")
                    .get("x")
                    .getAsInt());
            assertFalse(response.has("error"));

            dispatcher.flush();
            List<String> lines = Files.readAllLines(auditFile, StandardCharsets.UTF_8);
            assertEquals(1, lines.size());
            assertTrue(
                lines.get(0)
                    .contains(" | c1 | echo | {\"x\":1} | ok"));
            for (String line : lines) {
                assertFalse("audit log must never contain the token", line.contains(TOKEN));
            }
        }
    }

    @Test
    public void queryTokenWorksAndSupportsUrlEncoding() throws Exception {
        try (TestWsClient client = TestWsClient.open(port, rawUpgrade("/?foo=bar&token=" + TOKEN, null))) {
            assertEquals(101, client.status);
        }

        String weirdToken = "a+b/c=d";
        WebSocketRpcServer custom = new WebSocketRpcServer(
            settings(0, weirdToken),
            new RpcDispatcher(new FakeTickQueue(), null, () -> false, ProtocolContract.permissive()));
        custom.start();
        try {
            String encoded = URLEncoder.encode(weirdToken, "UTF-8");
            try (TestWsClient client = TestWsClient.open(custom.getPort(), rawUpgrade("/?token=" + encoded, null))) {
                assertEquals(101, client.status);
            }
            try (TestWsClient client = TestWsClient
                .open(custom.getPort(), rawUpgrade("/", "Authorization: Bearer " + weirdToken + "\r\n"))) {
                assertEquals(101, client.status);
            }
        } finally {
            custom.stop();
        }
    }

    @Test
    public void lowercaseBearerSchemeIsAccepted() throws Exception {
        try (TestWsClient client = TestWsClient
            .open(port, rawUpgrade("/", "authorization:   bearer    " + TOKEN + "\r\n"))) {
            assertEquals(101, client.status);
        }
    }

    @Test
    public void rejectsMissingOrWrongTokenWith401AndCloses() throws Exception {
        String[] requests = new String[] { rawUpgrade("/", null),
            rawUpgrade("/", "Authorization: Bearer wrong-token\r\n"), rawUpgrade("/?token=wrong-token", null) };
        for (String request : requests) {
            try (TestWsClient client = TestWsClient.open(port, request)) {
                assertEquals(401, client.status);
                assertTrue("server must close after 401", client.awaitsEof(3000));
            }
        }
        waitFor(() -> server.connectionCount() == 0, 3000);
    }

    @Test
    public void validTokenWithInvalidUpgradeReturns400() throws Exception {
        String request = "GET / HTTP/1.1\r\nHost: 127.0.0.1\r\nAuthorization: Bearer " + TOKEN + "\r\n\r\n";
        try (TestWsClient client = TestWsClient.open(port, request)) {
            assertEquals(400, client.status);
            assertTrue(client.awaitsEof(3000));
        }
    }

    @Test
    public void garbageHttpRequestDoesNotCrashServer() throws Exception {
        try (Socket socket = new Socket()) {
            socket.connect(new java.net.InetSocketAddress("127.0.0.1", port), 3000);
            socket.setSoTimeout(3000);
            OutputStream out = socket.getOutputStream();
            out.write("GARBAGE\r\n\r\n".getBytes(StandardCharsets.ISO_8859_1));
            out.flush();
            assertEquals(
                -1,
                socket.getInputStream()
                    .read());
        }
        assertTrue(server.isRunning());
        try (TestWsClient client = connectAuthorized()) {
            assertEquals(101, client.status);
        }
    }

    @Test
    public void pingIsAnsweredWithPong() throws Exception {
        try (TestWsClient client = connectAuthorized()) {
            byte[] payload = "ping-payload".getBytes(StandardCharsets.UTF_8);
            client.sendPing(payload);
            TestWsClient.WsFrame pong = client.readFrame(3000);
            assertNotNull(pong);
            assertEquals(0xA, pong.opcode);
            assertArrayEquals(payload, pong.payload);
        }
    }

    @Test
    public void fragmentedTextMessageWithInterleavedPing() throws Exception {
        dispatcher.register("echo", (params, ctx) -> params);
        String request = "{\"jsonrpc\":\"2.0\",\"id\":21,\"method\":\"echo\",\"params\":{\"frag\":true}}";
        byte[] bytes = request.getBytes(StandardCharsets.UTF_8);
        int split = bytes.length / 2;
        byte[] first = java.util.Arrays.copyOfRange(bytes, 0, split);
        byte[] second = java.util.Arrays.copyOfRange(bytes, split, bytes.length);
        try (TestWsClient client = connectAuthorized()) {
            client.sendFrame(0x1, false, first);
            client.sendPing("mid".getBytes(StandardCharsets.UTF_8));
            TestWsClient.WsFrame pong = client.readFrame(3000);
            assertNotNull(pong);
            assertEquals(0xA, pong.opcode);
            client.sendFrame(0x0, true, second);
            assertTrue(queue.awaitPendingAtLeast(1, 5000));
            queue.runTick();
            JsonObject response = parse(client.readText(5000));
            assertEquals(
                21,
                response.get("id")
                    .getAsInt());
            assertTrue(
                response.getAsJsonObject("result")
                    .get("frag")
                    .getAsBoolean());
        }
    }

    @Test
    public void notificationPushFromAnotherThread() throws Exception {
        AtomicReference<RpcContext> context = new AtomicReference<>();
        dispatcher.register("capture", (params, ctx) -> {
            context.set(ctx);
            return "ok";
        });
        try (TestWsClient client = connectAuthorized()) {
            expectRequestResponse(client, "{\"jsonrpc\":\"2.0\",\"id\":10,\"method\":\"capture\"}", 10);
            assertNotNull(context.get());
            Thread pusher = new Thread(() -> {
                for (int i = 0; i < 3; i++) {
                    JsonObject params = new JsonObject();
                    params.addProperty("seq", i);
                    context.get()
                        .notify("event", params);
                }
            });
            pusher.start();
            pusher.join(5000);
            assertFalse(pusher.isAlive());
            for (int i = 0; i < 3; i++) {
                JsonObject message = parse(client.readText(5000));
                assertEquals(
                    "2.0",
                    message.get("jsonrpc")
                        .getAsString());
                assertEquals(
                    "event",
                    message.get("method")
                        .getAsString());
                assertEquals(
                    i,
                    message.getAsJsonObject("params")
                        .get("seq")
                        .getAsInt());
                assertFalse(message.has("id"));
            }
        }
    }

    @Test
    public void onCloseCallbackRunsOnTickThreadAfterDisconnect() throws Exception {
        List<Thread> callbackThreads = Collections.synchronizedList(new ArrayList<Thread>());
        dispatcher.register("onClose", (params, ctx) -> {
            ctx.onClose(() -> callbackThreads.add(Thread.currentThread()));
            return "ok";
        });
        try (TestWsClient client = connectAuthorized()) {
            expectRequestResponse(client, "{\"jsonrpc\":\"2.0\",\"id\":1,\"method\":\"onClose\"}", 1);
            assertTrue(callbackThreads.isEmpty());
            client.sendClose(1000, "bye");
            TestWsClient.WsFrame closeReply = client.readFrame(5000);
            assertNotNull(closeReply);
            assertEquals(0x8, closeReply.opcode);
            assertTrue(queue.awaitPendingAtLeast(1, 5000));
            assertTrue(callbackThreads.isEmpty());
            queue.runTick();
            assertEquals(1, callbackThreads.size());
            assertEquals(Thread.currentThread(), callbackThreads.get(0));
            waitFor(() -> server.connectionCount() == 0, 5000);
        }
    }

    @Test
    public void abruptDisconnectDoesNotCrashServer() throws Exception {
        dispatcher.register("echo", (params, ctx) -> params);
        TestWsClient first = connectAuthorized();
        try {
            waitFor(() -> server.connectionCount() == 1, 5000);
            first.sendRaw(new byte[] { (byte) 0x81, (byte) 0x85, 0x00 });
        } finally {
            first.close();
        }
        waitFor(() -> server.connectionCount() == 0, 5000);
        assertTrue(server.isRunning());
        try (TestWsClient second = connectAuthorized()) {
            assertEquals(101, second.status);
            expectRequestResponse(
                second,
                "{\"jsonrpc\":\"2.0\",\"id\":2,\"method\":\"echo\",\"params\":{\"ok\":1}}",
                2);
        }
    }

    @Test
    public void unmaskedClientFrameGetsProtocolErrorClose() throws Exception {
        try (TestWsClient client = connectAuthorized()) {
            client.sendUnmaskedFrame(0x1, true, "{}".getBytes(StandardCharsets.UTF_8));
            TestWsClient.WsFrame close = client.readFrame(5000);
            assertNotNull(close);
            assertEquals(0x8, close.opcode);
            int code = ((close.payload[0] & 0xFF) << 8) | (close.payload[1] & 0xFF);
            assertEquals(1002, code);
            assertTrue(client.awaitsEof(3000));
        }
        assertTrue(server.isRunning());
        waitFor(() -> server.connectionCount() == 0, 5000);
        try (TestWsClient next = connectAuthorized()) {
            assertEquals(101, next.status);
        }
    }

    @Test
    public void invalidUtf8TextFrameGetsClose1007() throws Exception {
        try (TestWsClient client = connectAuthorized()) {
            client.sendFrame(0x1, true, new byte[] { (byte) 0xFF, (byte) 0xFE });
            TestWsClient.WsFrame close = client.readFrame(5000);
            assertNotNull(close);
            assertEquals(0x8, close.opcode);
            int code = ((close.payload[0] & 0xFF) << 8) | (close.payload[1] & 0xFF);
            assertEquals(1007, code);
        }
    }

    @Test
    public void binaryFrameGetsClose1003() throws Exception {
        try (TestWsClient client = connectAuthorized()) {
            client.sendFrame(0x2, true, new byte[] { 1, 2, 3 });
            TestWsClient.WsFrame close = client.readFrame(5000);
            assertNotNull(close);
            assertEquals(0x8, close.opcode);
            int code = ((close.payload[0] & 0xFF) << 8) | (close.payload[1] & 0xFF);
            assertEquals(1003, code);
        }
    }

    @Test
    public void fragmentedControlFrameGetsClose1002() throws Exception {
        try (TestWsClient client = connectAuthorized()) {
            client.sendFrame(0x9, false, new byte[] { 1 });
            TestWsClient.WsFrame close = client.readFrame(5000);
            assertNotNull(close);
            assertEquals(0x8, close.opcode);
            int code = ((close.payload[0] & 0xFF) << 8) | (close.payload[1] & 0xFF);
            assertEquals(1002, code);
        }
    }

    @Test
    public void invalidJsonFrameReturnsParseErrorAndKeepsConnectionAlive() throws Exception {
        dispatcher.register("ping", (params, ctx) -> "pong");
        try (TestWsClient client = connectAuthorized()) {
            client.sendText("not json");
            JsonObject parseError = parse(client.readText(5000));
            assertTrue(
                parseError.get("id")
                    .isJsonNull());
            assertEquals(
                -32700,
                parseError.getAsJsonObject("error")
                    .get("code")
                    .getAsInt());

            expectRequestResponse(client, "{\"jsonrpc\":\"2.0\",\"id\":2,\"method\":\"ping\"}", 2);
        }
    }

    @Test
    public void serverStartAndStopAreIdempotent() throws Exception {
        int originalPort = server.getPort();
        server.start();
        assertTrue(server.isRunning());
        assertEquals(originalPort, server.getPort());

        TestWsClient client = connectAuthorized();
        try {
            assertEquals(101, client.status);
            waitFor(() -> server.connectionCount() == 1, 5000);
            server.stop();
            assertFalse(server.isRunning());
            assertTrue(client.awaitsEof(3000));
            server.stop();
            assertFalse(server.isRunning());
        } finally {
            client.close();
        }

        server.start();
        try {
            assertTrue(server.isRunning());
            int restartedPort = server.getPort();
            assertTrue(restartedPort > 0);
            try (TestWsClient second = TestWsClient
                .open(restartedPort, rawUpgrade("/", "Authorization: Bearer " + TOKEN + "\r\n"))) {
                assertEquals(101, second.status);
            }
        } finally {
            server.stop();
        }
    }

    @Test
    public void serverInfoReturnsExpectedFieldsOverWebSocket() throws Exception {
        dispatcher.registerModule(new SessionApi(() -> 4242L, dispatcher::connectionCount, TeaSettings.defaults()));
        try (TestWsClient client = connectAuthorized()) {
            waitFor(() -> server.connectionCount() == 1, 5000);
            client.sendText("{\"jsonrpc\":\"2.0\",\"id\":\"info\",\"method\":\"session.info\"}");
            assertTrue(queue.awaitPendingAtLeast(1, 5000));
            queue.runTick();
            JsonObject response = parse(client.readText(5000));
            assertEquals(
                "info",
                response.get("id")
                    .getAsString());
            JsonObject result = response.getAsJsonObject("result");
            assertEquals(
                Tags.VERSION,
                result.get("modVersion")
                    .getAsString());
            assertEquals(
                SessionApi.PROTOCOL_VERSION,
                result.get("protocolVersion")
                    .getAsInt());
            assertEquals(
                TeaSettings.defaults().port,
                result.get("port")
                    .getAsInt());
            assertEquals(
                4242L,
                result.get("gameTime")
                    .getAsLong());
            assertEquals(
                1,
                result.get("connections")
                    .getAsInt());
        }
    }
}
