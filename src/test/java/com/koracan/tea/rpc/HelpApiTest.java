package com.koracan.tea.rpc;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import org.junit.Test;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.koracan.tea.model.ErrorCodes;

public class HelpApiTest {

    @Test
    public void protocolVersionsMatchSessionApi() {
        ProtocolContract contract = ProtocolContract.load();
        assertEquals(SessionApi.PROTOCOL_VERSION, contract.protocolVersion());
    }

    @Test
    public void listDescribesCapabilitiesAndErrorTable() {
        Harness harness = new Harness();
        JsonObject result = harness.result("{\"jsonrpc\":\"2.0\",\"id\":1,\"method\":\"help.list\"}");
        assertEquals(
            SessionApi.PROTOCOL_VERSION,
            result.get("protocolVersion")
                .getAsInt());

        Set<String> methodNames = new HashSet<String>();
        for (JsonObject method : objects(result, "methods")) {
            methodNames.add(
                method.get("name")
                    .getAsString());
            assertNotNull(method.get("group"));
            assertFalse(
                method.get("summary")
                    .getAsString()
                    .isEmpty());
            assertFalse(
                method.get("brief")
                    .getAsString()
                    .isEmpty());
            assertEquals(
                method.get("brief")
                    .getAsString(),
                briefOf(
                    method.get("summary")
                        .getAsString()));
        }
        assertTrue(methodNames.contains("help.list"));
        assertTrue(methodNames.contains("help.get"));
        assertTrue(methodNames.contains("transfer"));
        assertEquals(contractMethodCount(), methodNames.size());

        Set<String> groupIds = new HashSet<String>();
        for (JsonObject group : objects(result, "groups")) {
            groupIds.add(
                group.get("id")
                    .getAsString());
        }
        assertTrue(groupIds.contains("help"));

        Set<String> typeNames = new HashSet<String>();
        for (JsonObject type : objects(result, "types")) {
            typeNames.add(
                type.get("name")
                    .getAsString());
            assertFalse(
                type.get("description")
                    .getAsString()
                    .isEmpty());
        }
        assertTrue(typeNames.contains("Select"));
        assertTrue(typeNames.contains("ResourceSpec"));

        Set<String> conceptIds = new HashSet<String>();
        for (JsonObject concept : objects(result, "concepts")) {
            conceptIds.add(
                concept.get("id")
                    .getAsString());
        }
        assertTrue(conceptIds.contains("select-rules"));

        boolean sawNotFound = false;
        for (JsonObject error : objects(result, "errors")) {
            if (error.get("code")
                .getAsInt() == ErrorCodes.NOT_FOUND) {
                sawNotFound = true;
                assertFalse(
                    error.get("description")
                        .getAsString()
                        .isEmpty());
            }
        }
        assertTrue(sawNotFound);
    }

    @Test
    public void getMethodReturnsParamsTypesErrorsAndConcepts() {
        Harness harness = new Harness();
        JsonObject result = harness
            .result("{\"jsonrpc\":\"2.0\",\"id\":2,\"method\":\"help.get\",\"params\":{\"name\":\"transfer\"}}");
        assertEquals(
            "method",
            result.get("kind")
                .getAsString());
        assertEquals(
            "transfer",
            result.get("name")
                .getAsString());
        assertEquals(
            "containers",
            result.get("group")
                .getAsString());
        assertFalse(
            result.get("groupTitle")
                .getAsString()
                .isEmpty());
        assertFalse(
            result.get("summary")
                .getAsString()
                .isEmpty());
        assertFalse(
            result.get("result")
                .getAsString()
                .isEmpty());

        JsonArray params = result.getAsJsonArray("params");
        JsonObject from = null;
        for (JsonObject param : objects(result, "params")) {
            if ("from".equals(
                param.get("name")
                    .getAsString()))
                from = param;
        }
        assertNotNull(from);
        assertTrue(
            from.get("required")
                .getAsBoolean());
        assertEquals(
            "Select",
            from.get("type")
                .getAsString());
        assertEquals(6, params.size());

        boolean sawInvalidParams = false;
        for (JsonObject error : objects(result, "errors")) {
            if (error.get("code")
                .getAsInt() == ErrorCodes.INVALID_PARAMS) {
                sawInvalidParams = true;
                assertEquals(
                    "invalid_params",
                    error.get("name")
                        .getAsString());
                assertFalse(
                    error.get("description")
                        .getAsString()
                        .isEmpty());
            }
        }
        assertTrue(sawInvalidParams);

        assertTrue(
            result.getAsJsonArray("notes")
                .size() > 0);
        boolean sawSelect = false;
        for (JsonObject type : objects(result, "types")) {
            if ("Select".equals(
                type.get("name")
                    .getAsString())) {
                sawSelect = true;
                assertTrue(
                    type.getAsJsonArray("fields")
                        .size() > 0);
            }
        }
        assertTrue(sawSelect);
        boolean sawStackView = false;
        for (JsonObject type : objects(result, "types")) {
            if ("StackView".equals(
                type.get("name")
                    .getAsString()))
                sawStackView = true;
        }
        assertTrue(sawStackView);

        Set<String> conceptIds = new HashSet<String>();
        for (JsonObject concept : objects(result, "concepts")) {
            conceptIds.add(
                concept.get("id")
                    .getAsString());
        }
        assertTrue(conceptIds.contains("select-rules"));
        assertTrue(conceptIds.contains("item-queries"));
    }

    @Test
    public void getTypeExpandsTransitiveReferencedTypes() {
        Harness harness = new Harness();
        JsonObject result = harness
            .result("{\"jsonrpc\":\"2.0\",\"id\":3,\"method\":\"help.get\",\"params\":{\"name\":\"Scope\"}}");
        assertEquals(
            "type",
            result.get("kind")
                .getAsString());
        assertEquals(
            "Scope",
            result.get("name")
                .getAsString());
        Set<String> fieldNames = new HashSet<String>();
        for (JsonObject field : objects(result, "fields")) {
            fieldNames.add(
                field.get("name")
                    .getAsString());
        }
        assertTrue(fieldNames.contains("box"));
        assertTrue(fieldNames.contains("around"));
        assertTrue(fieldNames.contains("from"));

        Set<String> typeNames = new HashSet<String>();
        for (JsonObject type : objects(result, "types")) {
            typeNames.add(
                type.get("name")
                    .getAsString());
        }
        assertTrue(typeNames.contains("DimBox"));
        assertTrue(typeNames.contains("AroundScope"));
        assertTrue(typeNames.contains("FromScope"));
        assertTrue(typeNames.contains("Pos"));
        assertFalse(typeNames.contains("Scope"));
    }

    @Test
    public void getConceptReturnsMarkdown() {
        Harness harness = new Harness();
        JsonObject result = harness
            .result("{\"jsonrpc\":\"2.0\",\"id\":4,\"method\":\"help.get\",\"params\":{\"name\":\"select-rules\"}}");
        assertEquals(
            "concept",
            result.get("kind")
                .getAsString());
        assertEquals(
            "select-rules",
            result.get("id")
                .getAsString());
        assertFalse(
            result.get("title")
                .getAsString()
                .isEmpty());
        assertTrue(
            result.getAsJsonArray("markdown")
                .size() > 0);
    }

    @Test
    public void getUnknownNameIsNotFound() {
        Harness harness = new Harness();
        JsonObject response = harness
            .request("{\"jsonrpc\":\"2.0\",\"id\":5,\"method\":\"help.get\",\"params\":{\"name\":\"nope\"}}");
        JsonObject error = response.getAsJsonObject("error");
        assertEquals(
            ErrorCodes.NOT_FOUND,
            error.get("code")
                .getAsInt());
        assertTrue(
            error.get("message")
                .getAsString()
                .contains("nope"));
    }

    @Test
    public void getRequiresNameAndListRejectsUnknownParams() {
        Harness harness = new Harness();
        JsonObject missing = harness.request("{\"jsonrpc\":\"2.0\",\"id\":6,\"method\":\"help.get\",\"params\":{}}")
            .getAsJsonObject("error");
        assertEquals(
            ErrorCodes.INVALID_PARAMS,
            missing.get("code")
                .getAsInt());

        JsonObject unknown = harness
            .request("{\"jsonrpc\":\"2.0\",\"id\":7,\"method\":\"help.list\",\"params\":{\"bogus\":1}}")
            .getAsJsonObject("error");
        assertEquals(
            ErrorCodes.INVALID_PARAMS,
            unknown.get("code")
                .getAsInt());
        assertTrue(
            unknown.get("message")
                .getAsString()
                .contains("bogus"));
    }

    private static int contractMethodCount() {
        return ProtocolContract.load()
            .methodNames()
            .size();
    }

    private static String briefOf(String summary) {
        int cut = summary.length();
        for (int i = 0; i < summary.length(); i++) {
            char c = summary.charAt(i);
            if (c == '，' || c == '；' || c == '。' || c == '：') {
                cut = i;
                break;
            }
        }
        return summary.substring(0, cut)
            .trim();
    }

    private static List<JsonObject> objects(JsonObject parent, String key) {
        List<JsonObject> out = new ArrayList<JsonObject>();
        for (com.google.gson.JsonElement element : parent.getAsJsonArray(key)) {
            out.add(element.getAsJsonObject());
        }
        return out;
    }

    private static final class Harness {

        final FakeTickQueue queue = new FakeTickQueue();
        final List<String> sent = Collections.synchronizedList(new ArrayList<String>());
        final RpcDispatcher dispatcher;
        final RpcConnection connection;

        Harness() {
            Path audit = Paths.get(System.getProperty("java.io.tmpdir"), "tea-help-test-" + System.nanoTime() + ".log");
            dispatcher = new RpcDispatcher(queue, audit, () -> false, ProtocolContract.load());
            dispatcher.registerModule(new HelpApi(dispatcher.contract()));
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

        JsonObject result(String json) {
            JsonObject response = request(json);
            assertFalse(response.has("error"));
            return response.getAsJsonObject("result");
        }
    }
}
