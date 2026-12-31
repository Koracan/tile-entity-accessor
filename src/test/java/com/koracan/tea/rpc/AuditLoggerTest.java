package com.koracan.tea.rpc;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

public class AuditLoggerTest {

    @Rule
    public TemporaryFolder tempFolder = new TemporaryFolder();

    @Test
    public void drainsRecordsToFile() throws Exception {
        Path file = tempFolder.getRoot()
            .toPath()
            .resolve("logs")
            .resolve("tea-audit.log");
        AuditLogger logger = new AuditLogger(file, () -> true);
        try {
            logger.log("c1", "m1", "{\"a\":1}", "ok");
            logger.flush();
            List<String> lines = Files.readAllLines(file, StandardCharsets.UTF_8);
            assertEquals(1, lines.size());
            assertTrue(
                lines.get(0)
                    .contains(" | c1 | m1 | {\"a\":1} | ok"));
        } finally {
            logger.close();
        }
    }

    @Test
    public void enqueueDoesNotBlockWhenWriterIsStalledAndDropsOverflow() throws Exception {
        Path file = tempFolder.getRoot()
            .toPath()
            .resolve("audit.log");
        CountDownLatch writeStarted = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        AtomicBoolean first = new AtomicBoolean(true);
        AuditLogger.LineWriter writer = (path, line) -> {
            if (first.getAndSet(false)) {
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
            Files.write(
                path,
                line.getBytes(StandardCharsets.UTF_8),
                StandardOpenOption.CREATE,
                StandardOpenOption.WRITE,
                StandardOpenOption.APPEND);
        };
        AuditLogger logger = new AuditLogger(file, () -> true, 2, writer);
        try {
            logger.log("c1", "first", "{}", "ok");
            assertTrue(writeStarted.await(3000, TimeUnit.MILLISECONDS));
            Thread producer = new Thread(() -> {
                for (int i = 0; i < 20; i++) {
                    logger.log("c1", "m" + i, "{}", "ok");
                }
            });
            producer.start();
            producer.join(2000L);
            assertFalse("audit enqueue must not block when the queue is full", producer.isAlive());
        } finally {
            release.countDown();
        }
        logger.close();
        List<String> lines = Files.readAllLines(file, StandardCharsets.UTF_8);
        assertEquals(3, lines.size());
        assertTrue(
            lines.get(0)
                .contains(" | c1 | first | {} | ok"));
    }

    @Test
    public void closeFlushesPendingRecordsAndStopsAcceptingNewOnes() throws Exception {
        Path file = tempFolder.getRoot()
            .toPath()
            .resolve("close.log");
        AuditLogger logger = new AuditLogger(file, () -> true);
        logger.log("c1", "one", "{}", "ok");
        logger.log("c1", "two", "{}", "ok");
        logger.close();
        List<String> lines = Files.readAllLines(file, StandardCharsets.UTF_8);
        assertEquals(2, lines.size());
        logger.log("c1", "after-close", "{}", "ok");
        logger.close();
        logger.flush();
        lines = Files.readAllLines(file, StandardCharsets.UTF_8);
        assertEquals(2, lines.size());
    }

    @Test
    public void disabledLoggerDoesNotCreateFileOrWriter() throws Exception {
        Path file = tempFolder.getRoot()
            .toPath()
            .resolve("disabled.log");
        AuditLogger logger = new AuditLogger(file, () -> false);
        logger.log("c1", "m", "{}", "ok");
        logger.flush();
        logger.close();
        assertFalse(Files.exists(file));
    }
}
