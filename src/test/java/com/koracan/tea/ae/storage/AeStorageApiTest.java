package com.koracan.tea.ae.storage;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.util.LinkedHashMap;
import java.util.Map;

import org.junit.Test;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.koracan.tea.model.ErrorCodes;
import com.koracan.tea.model.ItemLookup;
import com.koracan.tea.model.ItemStackData;
import com.koracan.tea.model.Roles;
import com.koracan.tea.rpc.ApiRegistry;
import com.koracan.tea.rpc.RawRpcMethod;

public class AeStorageApiTest {

    private static final String NET = "n-0000000000000001";

    private static JsonObject json(String text) {
        return new JsonParser().parse(text)
            .getAsJsonObject();
    }

    private static Map<String, RawRpcMethod> register(AeStorageApi api) {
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
    public void registersOnlyExtractAndInjectAndInvokesService() throws Exception {
        FakeStorageAccess ae = new FakeStorageAccess(NET);
        FakeWorld world = new FakeWorld();
        FakeWorldContainer chest = new FakeWorldContainer("c-chest", "chest", "Chest");
        world.add(chest);
        chest.addSlot(0, Roles.STORAGE, 64, null);
        ItemStackData coal = new ItemStackData("minecraft:coal", 0, 1, "Coal", null, "");
        ae.addItem(coal, 12L);
        AeStorageApi api = new AeStorageApi(ae, world, ItemLookup.empty());
        Map<String, RawRpcMethod> methods = register(api);
        assertEquals(2, methods.size());
        assertTrue(methods.containsKey("ae.storage.extract"));
        assertTrue(methods.containsKey("ae.storage.inject"));

        JsonObject moved = (JsonObject) methods.get("ae.storage.extract")
            .invoke(
                json(
                    "{\"handle\":\"" + NET
                        + "\",\"resource\":{\"kind\":\"item\",\"item\":\"minecraft:coal\"},\"count\":5,\"to\":{\"handle\":\"c-chest\"}}"),
                null);
        assertEquals(
            5L,
            moved.get("moved")
                .getAsLong());
        assertFalse(
            moved.get("dryRun")
                .getAsBoolean());
        assertEquals(7L, ae.itemCount(coal));
        assertEquals(
            5,
            chest.slots.get(0)
                .get().count);

        JsonObject injected = (JsonObject) methods.get("ae.storage.inject")
            .invoke(json("{\"handle\":\"" + NET + "\",\"from\":{\"handle\":\"c-chest\"},\"dryRun\":true}"), null);
        assertEquals(
            5L,
            injected.get("moved")
                .getAsLong());
        assertTrue(
            injected.get("dryRun")
                .getAsBoolean());
    }

    @Test
    public void propagatesHandleErrorsThroughModule() throws Exception {
        FakeStorageAccess ae = new FakeStorageAccess(NET);
        FakeWorld world = new FakeWorld();
        AeStorageApi api = new AeStorageApi(ae, world, ItemLookup.empty());
        Map<String, RawRpcMethod> methods = register(api);
        try {
            methods.get("ae.storage.extract")
                .invoke(
                    json(
                        "{\"handle\":\"n-ffffffffffffffff\",\"resource\":{\"kind\":\"item\",\"item\":\"minecraft:coal\"},\"to\":{\"handle\":\"c-chest\"}}"),
                    null);
            org.junit.Assert.fail("expected TeaException");
        } catch (com.koracan.tea.model.TeaException ex) {
            assertEquals(ErrorCodes.UNKNOWN_HANDLE, ex.code);
        }
    }
}
