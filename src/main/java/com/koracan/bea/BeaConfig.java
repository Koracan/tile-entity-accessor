package com.koracan.bea;

import java.io.File;
import java.security.SecureRandom;

import net.minecraftforge.common.config.Configuration;

public class BeaConfig {

    public static int port = 25580;
    public static String bindAddress = "127.0.0.1";
    public static String token = "";
    public static boolean auditLog = true;
    public static boolean enableTestCommands = false;

    private static String randomToken() {
        byte[] bytes = new byte[24];
        new SecureRandom().nextBytes(bytes);
        StringBuilder sb = new StringBuilder();
        for (byte b : bytes) {
            sb.append(String.format("%02x", b));
        }
        return sb.toString();
    }

    public static void synchronizeConfiguration(File configFile) {
        Configuration configuration = new Configuration(configFile);
        configuration.load();

        port = configuration.getInt("port", "server", port, 1, 65535, "WebSocket JSON-RPC listen port");
        bindAddress = configuration.getString(
            "bindAddress",
            "server",
            bindAddress,
            "WebSocket JSON-RPC bind address. Keep 127.0.0.1 unless you really know what you are doing.");
        token = configuration.getString(
            "token",
            "server",
            "",
            "Bearer token required for WebSocket connections. Auto-generated when empty.");
        if (token == null || token.trim()
            .isEmpty()) {
            token = randomToken();
            configuration.get("server", "token", "")
                .set(token);
        }
        auditLog = configuration.getBoolean("auditLog", "server", auditLog, "Write an audit log of every RPC call");
        enableTestCommands = configuration
            .getBoolean("enableTestCommands", "debug", enableTestCommands, "Enable /bea debug world-setup commands");

        if (configuration.hasChanged()) {
            configuration.save();
        }
    }
}
