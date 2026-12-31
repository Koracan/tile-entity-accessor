package com.koracan.tea.ae.patterns;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import java.util.LinkedHashMap;
import java.util.Map;

import org.junit.Test;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.koracan.tea.ae.TestLookups;
import com.koracan.tea.model.Pos;
import com.koracan.tea.rpc.ApiRegistry;
import com.koracan.tea.rpc.RawRpcMethod;

public class AePatternsApiTest {

    private static final String NET = "n-0000000000000001";
    private static final String NODE = "p-aaaaaaaaaaaaaaaa";

    private static JsonObject json(String text) {
        return new JsonParser().parse(text)
            .getAsJsonObject();
    }

    private static Map<String, RawRpcMethod> register(AePatternsApi api) {
        final Map<String, RawRpcMethod> methods = new LinkedHashMap<String, RawRpcMethod>();
        api.register(new ApiRegistry() {

            @Override
            public void register(String method, RawRpcMethod implementation) {
                methods.put(method, implementation);
            }
        });
        return methods;
    }

    @Test
    public void delegatesToServiceThroughRegistry() throws Exception {
        FakePatternAccess access = new FakePatternAccess();
        access.addProvider(NET, NODE, new Pos(0, 1, 2, 3), -1, "TileInterface", "ME Interface", 9);
        access.blanks = 1;
        AePatternsApi api = new AePatternsApi(access, TestLookups.permissive());
        Map<String, RawRpcMethod> methods = register(api);

        Object providers = methods.get("ae.providers.list")
            .invoke(json("{\"handle\":\"" + NET + "\"}"), null);
        assertTrue(providers instanceof JsonObject);
        JsonObject providerResult = (JsonObject) providers;
        JsonArray providerArray = providerResult.getAsJsonArray("providers");
        assertEquals(1, providerArray.size());
        assertEquals(
            0,
            providerResult.get("dim")
                .getAsInt());
        assertFalse(providerResult.has("nextCursor"));
        assertFalse(providerResult.has("types"));
        JsonArray tuple = providerArray.get(0)
            .getAsJsonArray();
        assertEquals(7, tuple.size());
        assertEquals(
            NODE,
            tuple.get(0)
                .getAsString());
        JsonArray pos = tuple.get(1)
            .getAsJsonArray();
        assertEquals(3, pos.size());
        assertEquals(
            1,
            pos.get(0)
                .getAsInt());
        assertEquals(
            2,
            pos.get(1)
                .getAsInt());
        assertEquals(
            3,
            pos.get(2)
                .getAsInt());
        assertEquals(
            "",
            tuple.get(2)
                .getAsString());
        assertEquals(
            "TileInterface",
            tuple.get(3)
                .getAsString());
        assertEquals(
            "ME Interface",
            tuple.get(4)
                .getAsString());
        assertEquals(
            9,
            tuple.get(5)
                .getAsInt());
        assertEquals(
            0,
            tuple.get(6)
                .getAsInt());

        Object added = methods.get("ae.patterns.add")
            .invoke(
                json(
                    "{\"provider\":\"" + NODE
                        + "\",\"spec\":{\"type\":\"processing\",\"inputs\":[{\"item\":\"minecraft:coal\"}],"
                        + "\"outputs\":[{\"item\":\"minecraft:diamond\"}]}}"),
                null);
        assertTrue(added instanceof JsonObject);
        assertEquals(
            0,
            ((JsonObject) added).get("slot")
                .getAsInt());
        assertEquals(0, access.blanks);

        Object listed = methods.get("ae.patterns.list")
            .invoke(json("{\"handle\":\"" + NET + "\"}"), null);
        assertEquals(
            1,
            ((JsonObject) listed).getAsJsonArray("patterns")
                .size());

        Object removed = methods.get("ae.patterns.remove")
            .invoke(json("{\"provider\":\"" + NODE + "\",\"slot\":0}"), null);
        assertTrue(removed instanceof JsonObject);
        assertTrue(((JsonObject) removed).has("removed"));

        try {
            methods.get("ae.patterns.add")
                .invoke(json("{\"provider\":\"" + NODE + "\"}"), null);
            fail("expected invalid params");
        } catch (com.koracan.tea.rpc.RpcException e) {
            assertEquals(-32602, e.code);
        }
    }

    @Test
    public void providerListRendersCompactTuplesUsedCountsDimCompactionAndPaging() throws Exception {
        FakePatternAccess access = new FakePatternAccess();
        access.addProvider(NET, "p-a", new Pos(0, 1, 2, 3), -1, "TileInterface", "ME Interface", 9);
        access.addProvider(NET, "p-b", new Pos(1, 4, 5, 6), 1, "PartInterface", "ME Interface", 3);
        access.setProviderSlot("p-a", 0, "tok-0", PatternViewData.invalid());
        access.setProviderSlot("p-a", 2, "tok-2", PatternViewData.invalid());
        AePatternsApi api = new AePatternsApi(access, TestLookups.permissive());
        Map<String, RawRpcMethod> methods = register(api);

        JsonObject all = (JsonObject) methods.get("ae.providers.list")
            .invoke(json("{\"handle\":\"" + NET + "\"}"), null);
        assertFalse(all.has("dim"));
        assertFalse(all.has("nextCursor"));
        JsonArray providers = all.getAsJsonArray("providers");
        assertEquals(2, providers.size());
        JsonArray first = providers.get(0)
            .getAsJsonArray();
        assertEquals(
            "p-a",
            first.get(0)
                .getAsString());
        JsonArray firstPos = first.get(1)
            .getAsJsonArray();
        assertEquals(4, firstPos.size());
        assertEquals(
            0,
            firstPos.get(0)
                .getAsInt());
        assertEquals(
            1,
            firstPos.get(1)
                .getAsInt());
        assertEquals(
            2,
            firstPos.get(2)
                .getAsInt());
        assertEquals(
            3,
            firstPos.get(3)
                .getAsInt());
        assertEquals(
            "",
            first.get(2)
                .getAsString());
        assertEquals(
            "TileInterface",
            first.get(3)
                .getAsString());
        assertEquals(
            "ME Interface",
            first.get(4)
                .getAsString());
        assertEquals(
            9,
            first.get(5)
                .getAsInt());
        assertEquals(
            2,
            first.get(6)
                .getAsInt());

        JsonArray second = providers.get(1)
            .getAsJsonArray();
        assertEquals(
            "p-b",
            second.get(0)
                .getAsString());
        JsonArray secondPos = second.get(1)
            .getAsJsonArray();
        assertEquals(4, secondPos.size());
        assertEquals(
            1,
            secondPos.get(0)
                .getAsInt());
        assertEquals(
            4,
            secondPos.get(1)
                .getAsInt());
        assertEquals(
            5,
            secondPos.get(2)
                .getAsInt());
        assertEquals(
            6,
            secondPos.get(3)
                .getAsInt());
        assertEquals(
            "up",
            second.get(2)
                .getAsString());
        assertEquals(
            "PartInterface",
            second.get(3)
                .getAsString());
        assertEquals(
            "ME Interface",
            second.get(4)
                .getAsString());
        assertEquals(
            3,
            second.get(5)
                .getAsInt());
        assertEquals(
            0,
            second.get(6)
                .getAsInt());

        JsonObject page1 = (JsonObject) methods.get("ae.providers.list")
            .invoke(json("{\"handle\":\"" + NET + "\",\"limit\":1}"), null);
        assertEquals(
            0,
            page1.get("dim")
                .getAsInt());
        assertEquals(
            "1",
            page1.get("nextCursor")
                .getAsString());
        assertEquals(
            1,
            page1.getAsJsonArray("providers")
                .size());
        JsonArray page1Tuple = page1.getAsJsonArray("providers")
            .get(0)
            .getAsJsonArray();
        JsonArray page1Pos = page1Tuple.get(1)
            .getAsJsonArray();
        assertEquals(3, page1Pos.size());
        assertEquals(
            1,
            page1Pos.get(0)
                .getAsInt());
        assertEquals(
            2,
            page1Pos.get(1)
                .getAsInt());
        assertEquals(
            3,
            page1Pos.get(2)
                .getAsInt());

        JsonObject page2 = (JsonObject) methods.get("ae.providers.list")
            .invoke(json("{\"handle\":\"" + NET + "\",\"limit\":1,\"cursor\":\"1\"}"), null);
        assertEquals(
            1,
            page2.get("dim")
                .getAsInt());
        assertFalse(page2.has("nextCursor"));
        JsonArray page2Tuple = page2.getAsJsonArray("providers")
            .get(0)
            .getAsJsonArray();
        assertEquals(
            "p-b",
            page2Tuple.get(0)
                .getAsString());
        JsonArray page2Pos = page2Tuple.get(1)
            .getAsJsonArray();
        assertEquals(3, page2Pos.size());
        assertEquals(
            4,
            page2Pos.get(0)
                .getAsInt());
        assertEquals(
            5,
            page2Pos.get(1)
                .getAsInt());
        assertEquals(
            6,
            page2Pos.get(2)
                .getAsInt());
    }
}
