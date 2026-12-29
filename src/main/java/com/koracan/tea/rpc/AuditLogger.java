package com.koracan.tea.rpc;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.Instant;
import java.util.function.BooleanSupplier;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

/**
 * Appends one line per RPC request to a log file. The file path and the enabled flag are injectable so the dispatcher
 * can be unit tested without touching the real server log directory.
 */
final class AuditLogger {

    private static final Logger LOG = LogManager.getLogger("tea");
    private static final int MAX_PARAMS_CHARS = 512;
    private static final int MAX_OUTCOME_CHARS = 256;

    private final Path file;
    private final BooleanSupplier enabled;

    AuditLogger(Path file, BooleanSupplier enabled) {
        this.file = file;
        this.enabled = enabled;
    }

    /**
     * Writes one audit record. Never throws: audit failures must not break RPC handling.
     */
    synchronized void log(String connectionId, String method, String paramsSummary, String outcome) {
        if (file == null || enabled == null || !enabled.getAsBoolean()) {
            return;
        }
        try {
            Path parent = file.getParent();
            if (parent != null) {
                Files.createDirectories(parent);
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
            Files.write(
                file,
                line.getBytes(StandardCharsets.UTF_8),
                StandardOpenOption.CREATE,
                StandardOpenOption.WRITE,
                StandardOpenOption.APPEND);
        } catch (Exception e) {
            LOG.warn("Failed to write TEA audit log to " + file, e);
        }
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
