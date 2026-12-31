package com.koracan.tea.rpc;

import java.io.ByteArrayOutputStream;
import java.io.EOFException;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.Socket;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CharsetDecoder;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.atomic.AtomicBoolean;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

/**
 * One accepted WebSocket connection. A reader thread decodes RFC 6455 frames and a writer thread owns all socket
 * writes (draining a thread-safe outbox), so {@link RpcConnection#notify} is safe from any thread. The protocol layer
 * only hands complete text messages to the dispatcher; it never runs game logic itself.
 */
final class WebSocketSession {

    private static final Logger LOG = LogManager.getLogger("tea");
    private static final int MAX_MESSAGE_SIZE = 4 * 1024 * 1024;
    private static final int OUTBOX_CAPACITY = 64;

    private static final int OP_CONTINUATION = 0x0;
    private static final int OP_TEXT = 0x1;
    private static final int OP_BINARY = 0x2;
    private static final int OP_CLOSE = 0x8;
    private static final int OP_PING = 0x9;
    private static final int OP_PONG = 0xA;

    private static final Outbound POISON = new Outbound(-1, new byte[0], false);

    private final Socket socket;
    private final InputStream in;
    private final OutputStream out;
    private final RpcDispatcher dispatcher;
    private final Runnable onClosed;
    private final RpcConnection connection;
    private final BlockingQueue<Outbound> outbox;
    private final AtomicBoolean closed = new AtomicBoolean(false);

    private Thread readerThread;
    private Thread writerThread;

    WebSocketSession(Socket socket, InputStream in, OutputStream out, String connectionId, RpcDispatcher dispatcher,
        Runnable onClosed) {
        this(socket, in, out, connectionId, dispatcher, onClosed, OUTBOX_CAPACITY);
    }

    WebSocketSession(Socket socket, InputStream in, OutputStream out, String connectionId, RpcDispatcher dispatcher,
        Runnable onClosed, int outboxCapacity) {
        if (outboxCapacity <= 0) {
            throw new IllegalArgumentException("outboxCapacity must be positive");
        }
        this.socket = socket;
        this.in = in;
        this.out = out;
        this.dispatcher = dispatcher;
        this.onClosed = onClosed;
        this.connection = new RpcConnection(connectionId, dispatcher.tickQueue(), this::offerText);
        this.outbox = new ArrayBlockingQueue<Outbound>(outboxCapacity);
    }

    RpcConnection connection() {
        return connection;
    }

    boolean isClosed() {
        return closed.get();
    }

    synchronized void start() {
        if (closed.get()) {
            return;
        }
        dispatcher.registerConnection(connection);
        writerThread = new Thread(this::writerLoop, "tea-ws-writer-" + connection.connectionId());
        readerThread = new Thread(this::readerLoop, "tea-ws-reader-" + connection.connectionId());
        writerThread.setDaemon(true);
        readerThread.setDaemon(true);
        writerThread.start();
        readerThread.start();
    }

    synchronized void close() {
        if (!closed.compareAndSet(false, true)) {
            return;
        }
        outbox.offer(POISON);
        try {
            socket.close();
        } catch (IOException e) {
            LOG.debug("Failed to close TEA WebSocket connection " + connection.connectionId(), e);
        }
        Thread reader = readerThread;
        if (reader != null && reader != Thread.currentThread()) {
            reader.interrupt();
        }
        Thread writer = writerThread;
        if (writer != null && writer != Thread.currentThread()) {
            writer.interrupt();
        }
        dispatcher.removeConnection(connection.connectionId());
        connection.markClosed();
        if (onClosed != null) {
            try {
                onClosed.run();
            } catch (RuntimeException e) {
                LOG.debug("Session close callback failed", e);
            }
        }
    }

    private void offerText(String json) {
        enqueue(Outbound.text(json));
    }

    private boolean enqueue(Outbound message) {
        if (closed.get()) {
            return false;
        }
        if (outbox.offer(message)) {
            return true;
        }
        LOG.warn("TEA WebSocket outbox full for connection {}; closing slow connection", connection.connectionId());
        close();
        return false;
    }

    private void writerLoop() {
        try {
            while (true) {
                Outbound message = outbox.take();
                if (message == POISON) {
                    break;
                }
                writeFrame(out, message.opcode, message.payload);
                out.flush();
                if (message.closeAfter) {
                    break;
                }
            }
        } catch (InterruptedException e) {
            Thread.currentThread()
                .interrupt();
        } catch (IOException e) {
            LOG.debug("WebSocket writer stopped on connection " + connection.connectionId() + ": " + e.getMessage());
        } catch (RuntimeException e) {
            LOG.debug("WebSocket writer failure on connection " + connection.connectionId(), e);
        } finally {
            close();
        }
    }

    private void readerLoop() {
        try {
            ByteArrayOutputStream fragments = null;
            while (!closed.get()) {
                Frame frame = readClientFrame();
                if (frame == null) {
                    close();
                    return;
                }
                switch (frame.opcode) {
                    case OP_CLOSE:
                        handleCloseFrame(frame.payload);
                        return;
                    case OP_PING:
                        if (!closed.get()) {
                            enqueue(Outbound.frame(OP_PONG, frame.payload, false));
                        }
                        break;
                    case OP_PONG:
                        break;
                    case OP_TEXT:
                        if (fragments != null) {
                            throw new WebSocketProtocolException(1002, "unexpected data frame during fragmentation");
                        }
                        if (frame.fin) {
                            deliverText(frame.payload);
                        } else {
                            fragments = new ByteArrayOutputStream();
                            fragments.write(frame.payload);
                        }
                        break;
                    case OP_CONTINUATION:
                        if (fragments == null) {
                            throw new WebSocketProtocolException(1002, "unexpected continuation frame");
                        }
                        if ((long) fragments.size() + frame.payload.length > MAX_MESSAGE_SIZE) {
                            throw new WebSocketProtocolException(1009, "message too large");
                        }
                        fragments.write(frame.payload);
                        if (frame.fin) {
                            byte[] complete = fragments.toByteArray();
                            fragments = null;
                            deliverText(complete);
                        }
                        break;
                    case OP_BINARY:
                        throw new WebSocketProtocolException(1003, "binary frames not supported");
                    default:
                        throw new WebSocketProtocolException(1002, "unknown opcode");
                }
            }
        } catch (WebSocketProtocolException e) {
            sendCloseFrame(e.code, e.reason);
            Thread writer = writerThread;
            if (writer == null || !writer.isAlive()) {
                close();
            }
        } catch (IOException e) {
            // EOF, reset or socket closed by close().
            close();
        } catch (RuntimeException e) {
            LOG.debug("WebSocket reader failure on connection " + connection.connectionId(), e);
            close();
        }
    }

    private void handleCloseFrame(byte[] payload) throws WebSocketProtocolException {
        if (payload.length == 1) {
            throw new WebSocketProtocolException(1002, "invalid close frame payload");
        }
        if (payload.length >= 2) {
            int code = ((payload[0] & 0xFF) << 8) | (payload[1] & 0xFF);
            if (!isValidCloseCode(code)) {
                throw new WebSocketProtocolException(1002, "invalid close code");
            }
        }
        if (!closed.get()) {
            enqueue(Outbound.frame(OP_CLOSE, payload, true));
        }
    }

    private void sendCloseFrame(int code, String reason) {
        if (closed.get()) {
            return;
        }
        byte[] reasonBytes = reason == null ? new byte[0] : reason.getBytes(StandardCharsets.UTF_8);
        if (reasonBytes.length > 123) {
            reasonBytes = Arrays.copyOf(reasonBytes, 123);
        }
        byte[] payload = new byte[2 + reasonBytes.length];
        payload[0] = (byte) ((code >>> 8) & 0xFF);
        payload[1] = (byte) (code & 0xFF);
        System.arraycopy(reasonBytes, 0, payload, 2, reasonBytes.length);
        enqueue(Outbound.frame(OP_CLOSE, payload, true));
    }

    private void deliverText(byte[] payload) throws WebSocketProtocolException {
        String text;
        try {
            CharsetDecoder decoder = StandardCharsets.UTF_8.newDecoder()
                .onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT);
            text = decoder.decode(ByteBuffer.wrap(payload))
                .toString();
        } catch (CharacterCodingException e) {
            throw new WebSocketProtocolException(1007, "invalid UTF-8 in text frame");
        }
        try {
            dispatcher.handleFrame(connection, text);
        } catch (Throwable t) {
            LOG.error("Unexpected error while handling RPC frame", t);
        }
    }

    private Frame readClientFrame() throws IOException {
        int b0 = in.read();
        if (b0 < 0) {
            return null;
        }
        int b1 = in.read();
        if (b1 < 0) {
            throw new EOFException("Truncated WebSocket frame header");
        }
        boolean fin = (b0 & 0x80) != 0;
        if ((b0 & 0x70) != 0) {
            throw new WebSocketProtocolException(1002, "reserved bits set");
        }
        int opcode = b0 & 0x0F;
        if ((b1 & 0x80) == 0) {
            throw new WebSocketProtocolException(1002, "client frames must be masked");
        }
        long length = b1 & 0x7F;
        if (length == 126) {
            length = ((long) readByte() << 8) | readByte();
        } else if (length == 127) {
            length = 0;
            for (int i = 0; i < 8; i++) {
                length = (length << 8) | readByte();
            }
            if (length < 0) {
                throw new WebSocketProtocolException(1002, "invalid frame length");
            }
        }
        boolean control = (opcode & 0x08) != 0;
        if (control) {
            if (!fin) {
                throw new WebSocketProtocolException(1002, "fragmented control frame");
            }
            if (length > 125) {
                throw new WebSocketProtocolException(1002, "control frame too large");
            }
        }
        if (length > MAX_MESSAGE_SIZE) {
            throw new WebSocketProtocolException(1009, "frame too large");
        }
        byte[] mask = new byte[4];
        readFully(mask);
        byte[] payload = new byte[(int) length];
        readFully(payload);
        for (int i = 0; i < payload.length; i++) {
            payload[i] ^= mask[i & 3];
        }
        return new Frame(fin, opcode, payload);
    }

    private int readByte() throws IOException {
        int b = in.read();
        if (b < 0) {
            throw new EOFException("Truncated WebSocket frame");
        }
        return b;
    }

    private void readFully(byte[] buffer) throws IOException {
        int offset = 0;
        while (offset < buffer.length) {
            int read = in.read(buffer, offset, buffer.length - offset);
            if (read < 0) {
                throw new EOFException("Truncated WebSocket frame");
            }
            offset += read;
        }
    }

    private static void writeFrame(OutputStream out, int opcode, byte[] payload) throws IOException {
        int length = payload.length;
        byte[] header;
        if (length <= 125) {
            header = new byte[2];
            header[1] = (byte) length;
        } else if (length <= 65535) {
            header = new byte[4];
            header[1] = 126;
            header[2] = (byte) ((length >>> 8) & 0xFF);
            header[3] = (byte) (length & 0xFF);
        } else {
            header = new byte[10];
            header[1] = 127;
            long longLength = length;
            for (int i = 0; i < 8; i++) {
                header[2 + i] = (byte) ((longLength >>> (8 * (7 - i))) & 0xFF);
            }
        }
        header[0] = (byte) (0x80 | (opcode & 0x0F));
        out.write(header);
        out.write(payload);
    }

    private static boolean isValidCloseCode(int code) {
        if (code >= 3000 && code <= 4999) {
            return true;
        }
        if (code >= 1000 && code <= 1014) {
            return code != 1004 && code != 1005 && code != 1006;
        }
        return false;
    }

    private static final class Frame {

        final boolean fin;
        final int opcode;
        final byte[] payload;

        Frame(boolean fin, int opcode, byte[] payload) {
            this.fin = fin;
            this.opcode = opcode;
            this.payload = payload;
        }
    }

    private static final class Outbound {

        final int opcode;
        final byte[] payload;
        final boolean closeAfter;

        Outbound(int opcode, byte[] payload, boolean closeAfter) {
            this.opcode = opcode;
            this.payload = payload;
            this.closeAfter = closeAfter;
        }

        static Outbound text(String json) {
            return new Outbound(OP_TEXT, json.getBytes(StandardCharsets.UTF_8), false);
        }

        static Outbound frame(int opcode, byte[] payload, boolean closeAfter) {
            return new Outbound(opcode, payload, closeAfter);
        }
    }

    private static final class WebSocketProtocolException extends IOException {

        final int code;
        final String reason;

        WebSocketProtocolException(int code, String reason) {
            super(reason);
            this.code = code;
            this.reason = reason;
        }
    }
}
