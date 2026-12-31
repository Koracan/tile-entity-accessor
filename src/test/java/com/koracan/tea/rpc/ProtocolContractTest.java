package com.koracan.tea.rpc;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.junit.Test;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.koracan.tea.model.ErrorCodes;

public class ProtocolContractTest {

    @Test
    public void contractMethodNamesMatchSourceRegistrations() throws Exception {
        ProtocolContract contract = ProtocolContract.load();
        assertTrue(contract.isEnforced());
        assertTrue(contract.hasMethod("session.info"));
        ProtocolContract.MethodDef resolve = contract.method("items.resolve");
        assertNotNull(resolve);
        assertTrue(resolve.hasParam("query"));
        assertTrue(resolve.param("query").required);
        assertFalse(resolve.hasParam("bogus"));

        List<Path> files = new ArrayList<Path>();
        collectJavaFiles(
            projectRoot().resolve("src/main/java")
                .toFile(),
            files);
        Pattern constantPattern = Pattern.compile("static\\s+final\\s+String\\s+(\\w+)\\s*=\\s*\"([^\"]+)\"");
        Map<String, String> constants = new HashMap<String, String>();
        for (Path file : files) {
            String text = new String(Files.readAllBytes(file), StandardCharsets.UTF_8);
            Matcher matcher = constantPattern.matcher(text);
            while (matcher.find()) constants.put(matcher.group(1), matcher.group(2));
        }
        Pattern registrationPattern = Pattern
            .compile("\\.register\\s*\\(\\s*(?:\"([^\"]+)\"|([A-Za-z_][A-Za-z0-9_]*))\\s*,");
        Set<String> declared = new LinkedHashSet<String>();
        int registrationCount = 0;
        for (Path file : files) {
            String text = new String(Files.readAllBytes(file), StandardCharsets.UTF_8);
            Matcher matcher = registrationPattern.matcher(text);
            while (matcher.find()) {
                String literal = matcher.group(1);
                String name = literal != null ? literal : constants.get(matcher.group(2));
                if (name == null) {
                    fail("Unresolved RPC method constant " + matcher.group(2) + " in " + file);
                }
                declared.add(name);
                registrationCount++;
            }
        }
        assertEquals("duplicate registration site", declared.size(), registrationCount);
        assertEquals(new TreeSet<String>(contract.methodNames()), new TreeSet<String>(declared));
    }

    @Test
    public void dispatcherRejectsUnregisteredContractMethod() {
        Harness harness = new Harness(ProtocolContract.load());
        try {
            harness.dispatcher.register("not.in.contract", (params, ctx) -> "x");
            fail("registration must be rejected");
        } catch (IllegalArgumentException expected) {
            assertTrue(
                expected.getMessage()
                    .contains("not.in.contract"));
        }
        JsonObject response = harness.request("{\"jsonrpc\":\"2.0\",\"id\":1,\"method\":\"not.in.contract\"}");
        JsonObject error = response.getAsJsonObject("error");
        assertEquals(
            ErrorCodes.METHOD_NOT_FOUND,
            error.get("code")
                .getAsInt());
        assertEquals(
            "Method not found",
            error.get("message")
                .getAsString());
    }

    @Test
    public void dispatcherRejectsUnknownTopLevelParameter() {
        Harness harness = new Harness(ProtocolContract.load());
        AtomicBoolean invoked = new AtomicBoolean();
        harness.dispatcher.register("session.info", (params, ctx) -> {
            invoked.set(true);
            return new JsonObject();
        });
        JsonObject response = harness
            .request("{\"jsonrpc\":\"2.0\",\"id\":2,\"method\":\"session.info\",\"params\":{\"bogus\":1}}");
        assertEquals(
            2,
            response.get("id")
                .getAsInt());
        JsonObject error = response.getAsJsonObject("error");
        assertEquals(
            ErrorCodes.INVALID_PARAMS,
            error.get("code")
                .getAsInt());
        assertTrue(
            error.get("message")
                .getAsString()
                .contains("bogus"));
        assertFalse(invoked.get());
    }

    private static Path projectRoot() {
        Path dir = Paths.get("")
            .toAbsolutePath();
        while (dir != null) {
            if (Files.isDirectory(dir.resolve("src/main/resources/com/koracan/tea"))) return dir;
            dir = dir.getParent();
        }
        throw new IllegalStateException("Cannot locate project root");
    }

    private static void collectJavaFiles(File dir, List<Path> out) {
        File[] children = dir.listFiles();
        if (children == null) return;
        for (File child : children) {
            if (child.isDirectory()) collectJavaFiles(child, out);
            else if (child.getName()
                .endsWith(".java")) out.add(child.toPath());
        }
    }

    private static final class Harness {

        final FakeTickQueue queue = new FakeTickQueue();
        final List<String> sent = Collections.synchronizedList(new ArrayList<String>());
        final RpcDispatcher dispatcher;
        final RpcConnection connection;

        Harness(ProtocolContract contract) {
            Path audit = Paths
                .get(System.getProperty("java.io.tmpdir"), "tea-contract-test-" + System.nanoTime() + ".log");
            dispatcher = new RpcDispatcher(queue, audit, () -> false, contract);
            connection = new RpcConnection("c1", queue, sent::add);
            dispatcher.registerConnection(connection);
        }

        JsonObject request(String json) {
            sent.clear();
            dispatcher.handleFrame(connection, json);
            queue.runTick();
            assertEquals(1, sent.size());
            return new JsonParser().parse(sent.get(0))
                .getAsJsonObject();
        }
    }
}
