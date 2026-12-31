package com.koracan.tea.ae.patterns;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import java.util.LinkedHashMap;
import java.util.Map;

import org.junit.Test;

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
    public void registersTheFourPatternMethodsAndDelegatesToService() throws Exception {
        FakePatternAccess access = new FakePatternAccess();
        access.addProvider(NET, NODE, new Pos(0, 1, 2, 3), -1, "TileInterface", "ME Interface", 9);
        access.blanks = 1;
        AePatternsApi api = new AePatternsApi(access, TestLookups.permissive());
        Map<String, RawRpcMethod> methods = register(api);
        assertEquals(4, methods.size());
        assertNotNull(methods.get("ae.providers.list"));
        assertNotNull(methods.get("ae.patterns.list"));
        assertNotNull(methods.get("ae.patterns.add"));
        assertNotNull(methods.get("ae.patterns.remove"));

        Object providers = methods.get("ae.providers.list")
            .invoke(json("{\"handle\":\"" + NET + "\"}"), null);
        assertTrue(providers instanceof JsonObject);
        assertEquals(
            1,
            ((JsonObject) providers).getAsJsonArray("providers")
                .size());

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
}
