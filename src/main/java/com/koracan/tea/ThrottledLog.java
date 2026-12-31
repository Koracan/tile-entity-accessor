package com.koracan.tea;

import java.util.concurrent.TimeUnit;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

public final class ThrottledLog {

    private static final Logger LOG = LogManager.getLogger("tea");
    private static final long DEFAULT_INTERVAL_NANOS = TimeUnit.SECONDS.toNanos(10L);

    private final long intervalNanos;
    private long lastLogNanos = Long.MIN_VALUE;
    private long suppressed;

    public ThrottledLog() {
        this(DEFAULT_INTERVAL_NANOS);
    }

    public ThrottledLog(long intervalNanos) {
        this.intervalNanos = Math.max(0L, intervalNanos);
    }

    public synchronized void warn(String message, Throwable error) {
        long now = System.nanoTime();
        if (lastLogNanos != Long.MIN_VALUE && now - lastLogNanos < intervalNanos) {
            suppressed++;
            return;
        }
        String suffix = suppressed > 0 ? " (" + suppressed + " similar suppressed)" : "";
        lastLogNanos = now;
        suppressed = 0;
        LOG.warn(message + suffix, error);
    }
}
