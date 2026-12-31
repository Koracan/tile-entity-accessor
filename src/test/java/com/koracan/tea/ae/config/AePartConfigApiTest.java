package com.koracan.tea.ae.config;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.junit.Test;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.koracan.tea.ae.TestLookups;
import com.koracan.tea.model.ErrorCodes;
import com.koracan.tea.model.TeaException;
import com.koracan.tea.rpc.ApiRegistry;
import com.koracan.tea.rpc.RawRpcMethod;
import com.koracan.tea.rpc.RpcException;

public class AePartConfigApiTest {

    private static PartConfigServiceAdapter service() {
        return new PartConfigServiceAdapter(PartConfigFixtures.fixture());
    }

    private static Map<String, RawRpcMethod> register(AePartConfigApi api) {
        final Map<String, RawRpcMethod> methods = new LinkedHashMap<String, RawRpcMethod>();
        api.register(new ApiRegistry() {

            @Override
            public void register(String method, RawRpcMethod implementation) {
                methods.put(method, implementation);
            }
        });
        return methods;
    }

    private static List<String> listedHandles(JsonObject result) {
        List<String> handles = new ArrayList<String>();
        JsonArray parts = result.getAsJsonArray("parts");
        for (int i = 0; i < parts.size(); i++) {
            handles.add(
                parts.get(i)
                    .getAsJsonObject()
                    .get("node")
                    .getAsString());
        }
        return handles;
    }

    private static void assertInvalidParams(Runnable action) {
        try {
            action.run();
            fail("expected RpcException -32602");
        } catch (RpcException e) {
            assertEquals(-32602, e.code);
        }
    }

    private static void assertUnknownHandle(Runnable action) {
        try {
            action.run();
            fail("expected TeaException -32000");
        } catch (TeaException e) {
            assertEquals(ErrorCodes.UNKNOWN_HANDLE, e.code);
        }
    }

    @Test
    public void apiRegistersExactlyThePartConfigurationMethods() throws Exception {
        FakePartConfigAccess fake = PartConfigFixtures.fixture();
        Map<String, RawRpcMethod> methods = register(new AePartConfigApi(fake, TestLookups.permissive()));
        assertEquals(3, methods.size());
        assertTrue(methods.containsKey("ae.part.list"));
        assertTrue(methods.containsKey("ae.part.get"));
        assertTrue(methods.containsKey("ae.part.update"));
        assertFalse(methods.containsKey("ae.part.set"));
        assertFalse(methods.containsKey("ae.inspect"));

        JsonObject list = (JsonObject) methods.get("ae.part.list")
            .invoke(PartConfigFixtures.json("{\"handle\":\"" + PartConfigFixtures.NETWORK + "\"}"), null);
        assertEquals(
            6,
            list.getAsJsonArray("parts")
                .size());

        JsonObject get = (JsonObject) methods.get("ae.part.get")
            .invoke(PartConfigFixtures.json("{\"node\":\"" + PartConfigFixtures.STORAGE_BUS + "\"}"), null);
        assertEquals(
            PartConfigFixtures.STORAGE_BUS,
            get.getAsJsonObject("node")
                .get("handle")
                .getAsString());

        JsonObject update = (JsonObject) methods.get("ae.part.update")
            .invoke(
                PartConfigFixtures.json("{\"node\":\"" + PartConfigFixtures.INTERFACE + "\",\"priority\":9}"),
                null);
        assertEquals(
            9,
            update.get("priority")
                .getAsInt());
    }

    @Test
    public void listReturnsOnlyCapableNodesInDeterministicOrderWithCapabilities() {
        PartConfigServiceAdapter service = service();
        JsonObject result = service
            .list(PartConfigFixtures.json("{\"handle\":\"" + PartConfigFixtures.NETWORK + "\"}"));
        assertEquals(
            Arrays.asList(
                PartConfigFixtures.INTERFACE,
                PartConfigFixtures.STORAGE_BUS,
                PartConfigFixtures.LEVEL_EMITTER,
                PartConfigFixtures.TILE_INTERFACE,
                PartConfigFixtures.ADVANCED_EMITTER,
                PartConfigFixtures.OTHER_DIM),
            listedHandles(result));
        assertFalse(result.has("nextCursor"));

        JsonObject first = result.getAsJsonArray("parts")
            .get(0)
            .getAsJsonObject();
        assertEquals(
            PartConfigFixtures.INTERFACE,
            first.get("node")
                .getAsString());
        JsonObject pos = first.getAsJsonObject("pos");
        assertEquals(
            0,
            pos.get("dim")
                .getAsInt());
        assertEquals(
            10,
            pos.get("x")
                .getAsInt());
        assertEquals(
            64,
            pos.get("y")
                .getAsInt());
        assertEquals(
            20,
            pos.get("z")
                .getAsInt());
        assertEquals(
            "up",
            first.get("side")
                .getAsString());
        assertEquals(
            "PartInterface",
            first.get("type")
                .getAsString());
        assertEquals(
            "ME Interface",
            first.get("name")
                .getAsString());
        JsonObject caps = first.getAsJsonObject("capabilities");
        assertEquals(
            6,
            caps.entrySet()
                .size());
        assertTrue(
            caps.get("settings")
                .getAsBoolean());
        assertTrue(
            caps.get("priority")
                .getAsBoolean());
        assertTrue(
            caps.get("filter")
                .getAsBoolean());
        assertFalse(
            caps.get("oreFilter")
                .getAsBoolean());
        assertFalse(
            caps.get("levelEmitter")
                .getAsBoolean());
        assertTrue(
            caps.get("patternProvider")
                .getAsBoolean());

        JsonObject levelEmitter = result.getAsJsonArray("parts")
            .get(2)
            .getAsJsonObject();
        assertFalse(levelEmitter.has("side"));
        assertTrue(
            levelEmitter.getAsJsonObject("capabilities")
                .get("levelEmitter")
                .getAsBoolean());
    }

    @Test
    public void listSupportsBoxScopeAndDecimalCursorPaging() {
        PartConfigServiceAdapter service = service();
        JsonObject boxed = service.list(
            PartConfigFixtures.json(
                "{\"handle\":\"" + PartConfigFixtures.NETWORK
                    + "\",\"box\":{\"dim\":0,\"min\":[10,64,20],\"max\":[10,64,22]}}"));
        assertEquals(
            Arrays
                .asList(PartConfigFixtures.INTERFACE, PartConfigFixtures.STORAGE_BUS, PartConfigFixtures.LEVEL_EMITTER),
            listedHandles(boxed));

        JsonObject otherDim = service.list(
            PartConfigFixtures.json(
                "{\"handle\":\"" + PartConfigFixtures.NETWORK
                    + "\",\"box\":{\"dim\":1,\"min\":[10,64,20],\"max\":[10,64,20]}}"));
        assertEquals(Arrays.asList(PartConfigFixtures.OTHER_DIM), listedHandles(otherDim));

        JsonObject page1 = service
            .list(PartConfigFixtures.json("{\"handle\":\"" + PartConfigFixtures.NETWORK + "\",\"limit\":2}"));
        assertEquals(Arrays.asList(PartConfigFixtures.INTERFACE, PartConfigFixtures.STORAGE_BUS), listedHandles(page1));
        assertEquals(
            "2",
            page1.get("nextCursor")
                .getAsString());
        JsonObject page2 = service.list(
            PartConfigFixtures
                .json("{\"handle\":\"" + PartConfigFixtures.NETWORK + "\",\"limit\":2,\"cursor\":\"2\"}"));
        assertEquals(
            Arrays.asList(PartConfigFixtures.LEVEL_EMITTER, PartConfigFixtures.TILE_INTERFACE),
            listedHandles(page2));
        assertEquals(
            "4",
            page2.get("nextCursor")
                .getAsString());
        JsonObject page3 = service.list(
            PartConfigFixtures
                .json("{\"handle\":\"" + PartConfigFixtures.NETWORK + "\",\"limit\":2,\"cursor\":\"4\"}"));
        assertEquals(
            Arrays.asList(PartConfigFixtures.ADVANCED_EMITTER, PartConfigFixtures.OTHER_DIM),
            listedHandles(page3));
        assertFalse(page3.has("nextCursor"));

        JsonObject limited = service
            .list(PartConfigFixtures.json("{\"handle\":\"" + PartConfigFixtures.NETWORK + "\",\"limit\":5000}"));
        assertEquals(
            6,
            limited.getAsJsonArray("parts")
                .size());
        JsonObject pastEnd = service
            .list(PartConfigFixtures.json("{\"handle\":\"" + PartConfigFixtures.NETWORK + "\",\"cursor\":\"99\"}"));
        assertEquals(
            0,
            pastEnd.getAsJsonArray("parts")
                .size());
        assertFalse(pastEnd.has("nextCursor"));
    }

    @Test
    public void listRejectsMalformedParametersAndUnknownNetworks() {
        final PartConfigServiceAdapter service = service();
        assertInvalidParams(() -> service.list(PartConfigFixtures.json("{}")));
        assertInvalidParams(() -> service.list(PartConfigFixtures.json("{\"handle\":\"\"}")));
        assertInvalidParams(
            () -> service
                .list(PartConfigFixtures.json("{\"handle\":\"" + PartConfigFixtures.NETWORK + "\",\"limit\":0}")));
        assertInvalidParams(
            () -> service
                .list(PartConfigFixtures.json("{\"handle\":\"" + PartConfigFixtures.NETWORK + "\",\"cursor\":\"x\"}")));
        assertInvalidParams(
            () -> service
                .list(PartConfigFixtures.json("{\"handle\":\"" + PartConfigFixtures.NETWORK + "\",\"cursor\":\"\"}")));
        assertInvalidParams(
            () -> service.list(
                PartConfigFixtures.json(
                    "{\"handle\":\"" + PartConfigFixtures.NETWORK + "\",\"box\":{\"min\":[0,0,0],\"max\":[1,1,1]}}")));
        assertInvalidParams(
            () -> service.list(
                PartConfigFixtures.json(
                    "{\"handle\":\"" + PartConfigFixtures.NETWORK
                        + "\",\"box\":{\"dim\":0,\"min\":[1,0,0],\"max\":[0,1,1]}}")));
        assertInvalidParams(
            () -> service.list(
                PartConfigFixtures.json(
                    "{\"handle\":\"" + PartConfigFixtures.NETWORK
                        + "\",\"box\":{\"dim\":0,\"min\":[0,0],\"max\":[1,1,1]}}")));
        assertUnknownHandle(() -> service.list(PartConfigFixtures.json("{\"handle\":\"n-missing\"}")));
    }

    @Test
    public void getRendersInterfaceSettingsPriorityFilterAndUpgrades() {
        PartConfigServiceAdapter service = service();
        JsonObject result = service.get(PartConfigFixtures.json("{\"node\":\"" + PartConfigFixtures.INTERFACE + "\"}"));
        JsonObject node = result.getAsJsonObject("node");
        assertEquals(
            PartConfigFixtures.INTERFACE,
            node.get("handle")
                .getAsString());
        assertEquals(
            "up",
            node.get("side")
                .getAsString());
        assertEquals(
            "PartInterface",
            node.get("type")
                .getAsString());
        assertEquals(
            "ME Interface",
            node.get("name")
                .getAsString());
        assertEquals(
            PartConfigFixtures.NETWORK,
            node.get("network")
                .getAsString());
        assertEquals(
            10,
            node.getAsJsonObject("pos")
                .get("x")
                .getAsInt());

        JsonObject settings = result.getAsJsonObject("settings");
        assertEquals(
            "NO",
            settings.get("BLOCK")
                .getAsString());
        assertEquals(
            "NO",
            settings.get("SMART_BLOCK")
                .getAsString());
        JsonArray blockOptions = result.getAsJsonObject("settingOptions")
            .getAsJsonArray("BLOCK");
        assertEquals(
            "YES",
            blockOptions.get(0)
                .getAsString());
        assertEquals(
            "NO",
            blockOptions.get(1)
                .getAsString());
        assertEquals(
            3,
            result.get("priority")
                .getAsInt());
        JsonArray filterSlots = result.getAsJsonArray("filterSlots");
        assertEquals(9, filterSlots.size());
        JsonObject slot0 = filterSlots.get(0)
            .getAsJsonObject();
        assertEquals(
            "item",
            slot0.get("kind")
                .getAsString());
        assertEquals(
            "minecraft:coal",
            slot0.get("item")
                .getAsString());
        assertEquals(
            1L,
            slot0.get("count")
                .getAsLong());
        assertTrue(
            filterSlots.get(1)
                .isJsonNull());
        assertFalse(result.has("oreFilter"));
        assertFalse(result.has("levelEmitter"));
        JsonObject upgrades = result.getAsJsonObject("upgrades");
        assertEquals(
            1,
            upgrades.get("CRAFTING")
                .getAsInt());
        assertEquals(
            2,
            upgrades.get("PATTERN_CAPACITY")
                .getAsInt());
    }

    @Test
    public void getRendersStorageBusOreFilterFluidSlotsAndEmptyUpgrades() {
        PartConfigServiceAdapter service = service();
        JsonObject result = service
            .get(PartConfigFixtures.json("{\"node\":\"" + PartConfigFixtures.STORAGE_BUS + "\"}"));
        assertEquals(
            -5,
            result.get("priority")
                .getAsInt());
        assertEquals(
            "ingotIron",
            result.get("oreFilter")
                .getAsString());
        JsonArray slots = result.getAsJsonArray("filterSlots");
        assertEquals(3, slots.size());
        assertEquals(
            "minecraft:iron_ingot",
            slots.get(0)
                .getAsJsonObject()
                .get("item")
                .getAsString());
        assertTrue(
            slots.get(1)
                .isJsonNull());
        JsonObject fluid = slots.get(2)
            .getAsJsonObject();
        assertEquals(
            "fluid",
            fluid.get("kind")
                .getAsString());
        assertEquals(
            "water",
            fluid.get("fluid")
                .getAsString());
        assertEquals(
            1000L,
            fluid.get("amount")
                .getAsLong());
        assertTrue(result.has("upgrades"));
        assertEquals(
            0,
            result.getAsJsonObject("upgrades")
                .entrySet()
                .size());
        assertTrue(
            result.getAsJsonObject("capabilities")
                .get("oreFilter")
                .getAsBoolean());
    }

    @Test
    public void getRendersBasicAndAdvancedLevelEmitters() {
        PartConfigServiceAdapter service = service();
        JsonObject basic = service
            .get(PartConfigFixtures.json("{\"node\":\"" + PartConfigFixtures.LEVEL_EMITTER + "\"}"));
        JsonObject basicEmitter = basic.getAsJsonObject("levelEmitter");
        assertEquals(
            64L,
            basicEmitter.get("threshold")
                .getAsLong());
        assertEquals(
            12L,
            basicEmitter.get("stored")
                .getAsLong());
        assertFalse(basicEmitter.has("slots"));
        assertFalse(basic.has("priority"));
        assertFalse(basic.has("upgrades"));
        assertEquals(
            1,
            basic.getAsJsonArray("filterSlots")
                .size());
        assertTrue(
            basic.getAsJsonArray("filterSlots")
                .get(0)
                .isJsonNull());

        JsonObject advanced = service
            .get(PartConfigFixtures.json("{\"node\":\"" + PartConfigFixtures.ADVANCED_EMITTER + "\"}"));
        JsonArray slots = advanced.getAsJsonObject("levelEmitter")
            .getAsJsonArray("slots");
        assertEquals(6, slots.size());
        JsonObject slot0 = slots.get(0)
            .getAsJsonObject();
        assertEquals(
            0,
            slot0.get("index")
                .getAsInt());
        assertEquals(
            100L,
            slot0.get("threshold")
                .getAsLong());
        assertTrue(
            slot0.get("active")
                .getAsBoolean());
        assertFalse(
            slot0.get("inverted")
                .getAsBoolean());
        JsonObject slot3 = slots.get(3)
            .getAsJsonObject();
        assertFalse(
            slot3.get("active")
                .getAsBoolean());
        assertTrue(
            slot3.get("inverted")
                .getAsBoolean());
        assertEquals(
            3L,
            slot3.get("stored")
                .getAsLong());
    }

    @Test
    public void getReturnsCapabilitylessNodeWithoutOptionalFields() {
        PartConfigServiceAdapter service = service();
        JsonObject result = service
            .get(PartConfigFixtures.json("{\"node\":\"" + PartConfigFixtures.CONTROLLER + "\"}"));
        JsonObject caps = result.getAsJsonObject("capabilities");
        for (String key : Arrays
            .asList("settings", "priority", "filter", "oreFilter", "levelEmitter", "patternProvider")) {
            assertFalse(
                caps.get(key)
                    .getAsBoolean());
        }
        assertFalse(result.has("settings"));
        assertFalse(result.has("settingOptions"));
        assertFalse(result.has("priority"));
        assertFalse(result.has("filterSlots"));
        assertFalse(result.has("oreFilter"));
        assertFalse(result.has("upgrades"));
        assertFalse(result.has("levelEmitter"));
    }

    @Test
    public void getRejectsMissingOrUnknownNodes() {
        final PartConfigServiceAdapter service = service();
        final String missing = PartConfigFixtures.INTERFACE;
        assertInvalidParams(() -> service.get(PartConfigFixtures.json("{}")));
        assertInvalidParams(() -> service.get(PartConfigFixtures.json("{\"node\":\"\"}")));
        assertInvalidParams(() -> service.get(PartConfigFixtures.json("{\"node\":5}")));
        assertUnknownHandle(() -> service.get(PartConfigFixtures.json("{\"node\":\"p-does-not-exist\"}")));
    }
}
