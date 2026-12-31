package com.koracan.tea.rpc;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

import org.junit.Test;

import com.google.gson.JsonObject;

public class WebSocketSessionTest {

    @Test
    public void boundedOutboxClosesSlowConnection() throws Exception {
        FakeTickQueue queue = new FakeTickQueue();
        RpcDispatcher dispatcher = new RpcDispatcher(queue, null, () -> false, ProtocolContract.permissive());
        ServerSocket listener = new ServerSocket(0, 1, InetAddress.getByName("127.0.0.1"));
        Socket client = new Socket(InetAddress.getByName("127.0.0.1"), listener.getLocalPort());
        Socket serverSocket = listener.accept();
        CountDownLatch writeStarted = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        OutputStream blockedOut = new OutputStream() {

            @Override
            public void write(int b) throws IOException {
                block();
            }

            @Override
            public void write(byte[] b, int off, int len) throws IOException {
                block();
            }

            private void block() throws IOException {
                writeStarted.countDown();
                try {
                    if (!release.await(5, TimeUnit.SECONDS)) {
                        throw new IOException("timed out");
                    }
                } catch (InterruptedException e) {
                    Thread.currentThread()
                        .interrupt();
                    throw new IOException("interrupted", e);
                }
            }
        };
        AtomicBoolean onClosedCalled = new AtomicBoolean();
        WebSocketSession session = new WebSocketSession(
            serverSocket,
            serverSocket.getInputStream(),
            blockedOut,
            "c1",
            dispatcher,
            () -> onClosedCalled.set(true),
            1);
        try {
            session.start();
            JsonObject params = new JsonObject();
            params.addProperty("seq", 1);
            session.connection()
                .notify("event", params);
            assertTrue(writeStarted.await(3000, TimeUnit.MILLISECONDS));
            session.connection()
                .notify("event", params);
            assertFalse(session.isClosed());
            session.connection()
                .notify("event", params);
            assertTrue(session.isClosed());
            assertTrue(
                session.connection()
                    .isClosed());
            assertTrue(onClosedCalled.get());
            assertEquals(0, dispatcher.connectionCount());
        } finally {
            release.countDown();
            session.close();
            client.close();
            listener.close();
            dispatcher.close();
        }
    }
}
