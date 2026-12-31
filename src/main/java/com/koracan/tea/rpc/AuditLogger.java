package com.koracan.tea.rpc;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.Instant;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.BooleanSupplier;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

final class AuditLogger {

    private static final Logger LOG = LogManager.getLogger("tea");
    private static final int MAX_PARAMS_CHARS = 512;
    private static final int MAX_OUTCOME_CHARS = 256;
    static final int DEFAULT_QUEUE_CAPACITY = 1024;
    private static final long DROP_WARN_INTERVAL_NANOS = TimeUnit.SECONDS.toNanos(10L);

    interface LineWriter {

        void write(Path file, String line) throws IOException;
    }

    private final Path file;
    private final BooleanSupplier enabled;
    private final int capacity;
    private final LineWriter lineWriter;
    private final BlockingQueue<String> queue;
    private final AtomicBoolean closed = new AtomicBoolean(false);
    private final AtomicLong dropped = new AtomicLong();
    private final AtomicLong lastDropWarnNanos = new AtomicLong(Long.MIN_VALUE);
    private final AtomicInteger pending = new AtomicInteger();
    private final Object lifecycleLock = new Object();
    private final Object enqueueLock = new Object();
    private final Object drainMonitor = new Object();
    private volatile Thread writerThread;

    AuditLogger(Path file, BooleanSupplier enabled) {
        this(file, enabled, DEFAULT_QUEUE_CAPACITY);
    }

    AuditLogger(Path file, BooleanSupplier enabled, int capacity) {
        this(file, enabled, capacity, AuditLogger::appendLine);
    }

    AuditLogger(Path file, BooleanSupplier enabled, int capacity, LineWriter lineWriter) {
        if (capacity <= 0) {
            throw new IllegalArgumentException("capacity must be positive");
        }
        if (lineWriter == null) {
            throw new NullPointerException("lineWriter");
        }
        this.file = file;
        this.enabled = enabled;
        this.capacity = capacity;
        this.lineWriter = lineWriter;
        this.queue = new ArrayBlockingQueue<String>(capacity);
    }

    void log(String connectionId, String method, String paramsSummary, String outcome) {
        try {
            if (file == null || enabled == null || !enabled.getAsBoolean()) {
                return;
            }
            String line = Instant.now() + " | "
                + sanitize(connectionId, 64)
                + " | "
                + sanitize(method, 128)
                + " | "
                + sanitize(paramsSummary, MAX_PARAMS_CHARS)
                + " | "
                + sanitize(outcome, MAX_OUTCOME_CHARS)
                + "\n";
            ensureWriterStarted();
            synchronized (enqueueLock) {
                if (closed.get()) {
                    return;
                }
                pending.incrementAndGet();
                if (!queue.offer(line)) {
                    pending.decrementAndGet();
                    onDrop();
                }
            }
        } catch (Throwable t) {
            LOG.warn("Failed to enqueue TEA audit record", t);
        }
    }

    void flush() {
        if (pending.get() == 0) {
            return;
        }
        synchronized (drainMonitor) {
            while (pending.get() > 0) {
                try {
                    drainMonitor.wait(50L);
                } catch (InterruptedException e) {
                    Thread.currentThread()
                        .interrupt();
                    return;
                }
            }
        }
    }

    void close() {
        synchronized (enqueueLock) {
            closed.set(true);
        }
        Thread writer;
        synchronized (lifecycleLock) {
            writer = writerThread;
        }
        if (writer != null && writer != Thread.currentThread()) {
            try {
                writer.join();
            } catch (InterruptedException e) {
                Thread.currentThread()
                    .interrupt();
            }
        }
        flush();
    }

    private void ensureWriterStarted() {
        if (writerThread != null) {
            return;
        }
        synchronized (lifecycleLock) {
            if (writerThread != null || closed.get()) {
                return;
            }
            Thread thread = new Thread(this::writerLoop, "tea-audit-writer");
            thread.setDaemon(true);
            writerThread = thread;
            thread.start();
        }
    }

    private void writerLoop() {
        try {
            while (true) {
                String line;
                if (closed.get()) {
                    line = queue.poll();
                    if (line == null) {
                        break;
                    }
                } else {
                    try {
                        line = queue.poll(25L, TimeUnit.MILLISECONDS);
                    } catch (InterruptedException e) {
                        continue;
                    }
                    if (line == null) {
                        continue;
                    }
                }
                try {
                    lineWriter.write(file, line);
                } catch (Exception e) {
                    LOG.warn("Failed to write TEA audit log to " + file, e);
                } finally {
                    if (pending.decrementAndGet() == 0) {
                        synchronized (drainMonitor) {
                            drainMonitor.notifyAll();
                        }
                    }
                }
            }
        } catch (Throwable t) {
            LOG.error("TEA audit writer failed", t);
            pending.set(0);
            synchronized (drainMonitor) {
                drainMonitor.notifyAll();
            }
        }
    }

    private void onDrop() {
        long total = dropped.incrementAndGet();
        long now = System.nanoTime();
        long last = lastDropWarnNanos.get();
        if (last != Long.MIN_VALUE && now - last < DROP_WARN_INTERVAL_NANOS) {
            return;
        }
        if (lastDropWarnNanos.compareAndSet(last, now)) {
            LOG.warn(
                "TEA audit log queue is full (capacity {}); dropped {} record(s)",
                Integer.valueOf(capacity),
                Long.valueOf(total));
        }
    }

    private static void appendLine(Path file, String line) throws IOException {
        Path parent = file.getParent();
        if (parent != null) {
            Files.createDirectories(parent);
        }
        Files.write(
            file,
            line.getBytes(StandardCharsets.UTF_8),
            StandardOpenOption.CREATE,
            StandardOpenOption.WRITE,
            StandardOpenOption.APPEND);
    }

    private static String sanitize(String value, int maxChars) {
        if (value == null) {
            return "-";
        }
        String cleaned = value.replace('\r', ' ')
            .replace('\n', ' ')
            .replace('\t', ' ');
        if (cleaned.length() > maxChars) {
            cleaned = cleaned.substring(0, maxChars) + "...";
        }
        return cleaned;
    }
}
