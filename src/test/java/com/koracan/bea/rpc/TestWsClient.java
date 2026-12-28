package com.koracan.bea.rpc;

import java.io.ByteArrayOutputStream;
import java.io.Closeable;
import java.io.EOFException;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.net.SocketTimeoutException;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.TreeMap;

/** Minimal raw-socket WebSocket client used only by unit tests. */
final class TestWsClient implements Closeable {

    static final String RFC_KEY = "dGhlIHNhbXBsZSBub25jZQ==";
    static final String RFC_ACCEPT = "s3pPLMBiTxaQ9kYGzzhZRbK+xOo=";

    private final Socket socket;
    private final InputStream in;
    private final OutputStream out;

    final int status;
    final String responseHead;
    final Map<String, String> headers = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);

    private TestWsClient(Socket socket, InputStream in, OutputStream out, int status, String responseHead) {
        this.socket = socket;
        this.in = in;
        this.out = out;
        this.status = status;
        this.responseHead = responseHead;
        parseHeaders(responseHead);
    }

    static TestWsClient open(int port, String rawRequest) throws IOException {
        Socket socket = new Socket();
        socket.connect(new InetSocketAddress("127.0.0.1", port), 5000);
        socket.setTcpNoDelay(true);
        socket.setSoTimeout(5000);
        InputStream in = socket.getInputStream();
        OutputStream out = socket.getOutputStream();
        out.write(rawRequest.getBytes(StandardCharsets.ISO_8859_1));
        out.flush();
        String head = readHttpResponseHead(in);
        int status = parseStatus(head);
        return new TestWsClient(socket, in, out, status, head);
    }

    static String upgradeRequest(String target, String authorizationHeader) {
        StringBuilder sb = new StringBuilder();
        sb.append("GET ")
            .append(target)
            .append(" HTTP/1.1\r\n");
        sb.append("Host: 127.0.0.1\r\n");
        sb.append("Upgrade: websocket\r\n");
        sb.append("Connection: Upgrade\r\n");
        sb.append("Sec-WebSocket-Key: ")
            .append(RFC_KEY)
            .append("\r\n");
        sb.append("Sec-WebSocket-Version: 13\r\n");
        if (authorizationHeader != null) {
            sb.append("Authorization: ")
                .append(authorizationHeader)
                .append("\r\n");
        }
        sb.append("\r\n");
        return sb.toString();
    }

    static String readHttpResponseHead(InputStream in) throws IOException {
        ByteArrayOutputStream buffer = new ByteArrayOutputStream();
        int match = 0;
        while (match < 4) {
            int b = in.read();
            if (b < 0) {
                break;
            }
            buffer.write(b);
            if (b == '\r') {
                match = (match == 0 || match == 2) ? match + 1 : 1;
            } else if (b == '\n') {
                match = (match == 1 || match == 3) ? match + 1 : 0;
            } else {
                match = 0;
            }
        }
        return new String(buffer.toByteArray(), StandardCharsets.ISO_8859_1);
    }

    private static int parseStatus(String head) {
        String firstLine = head;
        int crlf = firstLine.indexOf("\r\n");
        if (crlf >= 0) {
            firstLine = firstLine.substring(0, crlf);
        }
        String[] parts = firstLine.split(" ");
        if (parts.length < 2) {
            return -1;
        }
        try {
            return Integer.parseInt(parts[1]);
        } catch (NumberFormatException e) {
            return -1;
        }
    }

    private void parseHeaders(String head) {
        String[] lines = head.split("\r\n");
        for (int i = 1; i < lines.length; i++) {
            String line = lines[i];
            int colon = line.indexOf(':');
            if (colon <= 0) {
                continue;
            }
            headers.put(
                line.substring(0, colon)
                    .trim(),
                line.substring(colon + 1)
                    .trim());
        }
    }

    String header(String name) {
        return headers.get(name);
    }

    void sendText(String text) throws IOException {
        sendFrame(0x1, true, text.getBytes(StandardCharsets.UTF_8));
    }

    void sendFrame(int opcode, boolean fin, byte[] payload) throws IOException {
        byte[] maskBytes = new byte[] { (byte) 0x37, (byte) 0xFA, (byte) 0x21, (byte) 0x3D };
        int length = payload.length;
        ByteArrayOutputStream header = new ByteArrayOutputStream();
        header.write((fin ? 0x80 : 0x00) | (opcode & 0x0F));
        if (length <= 125) {
            header.write(0x80 | length);
        } else if (length <= 65535) {
            header.write(0x80 | 126);
            header.write((length >>> 8) & 0xFF);
            header.write(length & 0xFF);
        } else {
            header.write(0x80 | 127);
            long longLength = length;
            for (int i = 0; i < 8; i++) {
                header.write((int) ((longLength >>> (8 * (7 - i))) & 0xFF));
            }
        }
        header.write(maskBytes);
        byte[] masked = new byte[length];
        for (int i = 0; i < length; i++) {
            masked[i] = (byte) (payload[i] ^ maskBytes[i & 3]);
        }
        synchronized (out) {
            out.write(header.toByteArray());
            out.write(masked);
            out.flush();
        }
    }

    void sendPing(byte[] payload) throws IOException {
        sendFrame(0x9, true, payload);
    }

    void sendClose(int code, String reason) throws IOException {
        byte[] reasonBytes = reason.getBytes(StandardCharsets.UTF_8);
        byte[] payload = new byte[2 + reasonBytes.length];
        payload[0] = (byte) ((code >>> 8) & 0xFF);
        payload[1] = (byte) (code & 0xFF);
        System.arraycopy(reasonBytes, 0, payload, 2, reasonBytes.length);
        sendFrame(0x8, true, payload);
    }

    void sendUnmaskedFrame(int opcode, boolean fin, byte[] payload) throws IOException {
        ByteArrayOutputStream frame = new ByteArrayOutputStream();
        frame.write((fin ? 0x80 : 0x00) | (opcode & 0x0F));
        if (payload.length <= 125) {
            frame.write(payload.length);
        } else {
            frame.write(126);
            frame.write((payload.length >>> 8) & 0xFF);
            frame.write(payload.length & 0xFF);
        }
        frame.write(payload);
        synchronized (out) {
            out.write(frame.toByteArray());
            out.flush();
        }
    }

    WsFrame readFrame(int timeoutMs) throws IOException {
        socket.setSoTimeout(timeoutMs);
        int b0 = in.read();
        if (b0 < 0) {
            return null;
        }
        int b1 = in.read();
        if (b1 < 0) {
            return null;
        }
        boolean fin = (b0 & 0x80) != 0;
        int opcode = b0 & 0x0F;
        boolean masked = (b1 & 0x80) != 0;
        if (masked) {
            throw new IOException("Server frame unexpectedly masked");
        }
        long length = b1 & 0x7F;
        if (length == 126) {
            length = ((long) readByte() << 8) | readByte();
        } else if (length == 127) {
            length = 0;
            for (int i = 0; i < 8; i++) {
                length = (length << 8) | readByte();
            }
        }
        byte[] payload = new byte[(int) length];
        int offset = 0;
        while (offset < payload.length) {
            int read = in.read(payload, offset, payload.length - offset);
            if (read < 0) {
                throw new EOFException("Truncated frame payload");
            }
            offset += read;
        }
        return new WsFrame(fin, opcode, payload);
    }

    String readText(int timeoutMs) throws IOException {
        WsFrame frame = readFrame(timeoutMs);
        if (frame == null) {
            throw new EOFException("Connection closed while waiting for a text frame");
        }
        if (frame.opcode != 0x1) {
            throw new IOException("Expected text frame but got opcode " + frame.opcode);
        }
        return new String(frame.payload, StandardCharsets.UTF_8);
    }

    int readToEof(int timeoutMs) throws IOException {
        socket.setSoTimeout(timeoutMs);
        try {
            int b = in.read();
            return b;
        } catch (SocketTimeoutException e) {
            return -2;
        }
    }

    /** Reads and discards bytes until EOF; returns false on timeout. */
    boolean awaitsEof(int timeoutMs) throws IOException {
        socket.setSoTimeout(timeoutMs);
        try {
            while (true) {
                if (in.read() < 0) {
                    return true;
                }
            }
        } catch (SocketTimeoutException e) {
            return false;
        }
    }

    void sendRaw(byte[] bytes) throws IOException {
        synchronized (out) {
            out.write(bytes);
            out.flush();
        }
    }

    private int readByte() throws IOException {
        int b = in.read();
        if (b < 0) {
            throw new EOFException("Truncated frame");
        }
        return b;
    }

    @Override
    public void close() {
        try {
            socket.close();
        } catch (IOException ignored) {
            // Ignore test cleanup failures.
        }
    }

    static final class WsFrame {

        final boolean fin;
        final int opcode;
        final byte[] payload;

        WsFrame(boolean fin, int opcode, byte[] payload) {
            this.fin = fin;
            this.opcode = opcode;
            this.payload = payload;
        }

        String text() {
            return new String(payload, StandardCharsets.UTF_8);
        }
    }
}
