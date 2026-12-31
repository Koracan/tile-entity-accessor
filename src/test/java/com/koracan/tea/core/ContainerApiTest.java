package com.koracan.tea.core;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.Map;

import org.junit.Test;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.koracan.tea.model.ErrorCodes;
import com.koracan.tea.model.ItemLookup;
import com.koracan.tea.model.ItemStackData;
import com.koracan.tea.model.MachineState;
import com.koracan.tea.model.PartInfo;
import com.koracan.tea.model.Pos;
import com.koracan.tea.model.Roles;
import com.koracan.tea.rpc.ApiRegistry;
import com.koracan.tea.rpc.RawRpcMethod;
import com.koracan.tea.rpc.RpcContext;
import com.koracan.tea.rpc.RpcException;

public class ContainerApiTest {

    private static ItemStackData coal(int count) {
        return TestData.stack("minecraft:coal", 0, count, "Coal");
    }

    private static ItemStackData iron(int count) {
        return TestData.stack("minecraft:iron_ingot", 0, count, "Iron Ingot");
    }

    private static ItemStackData coke(int count) {
        return TestData.stack("gregtech:coke", 0, count, "Coke");
    }

    private static FakeWorldGateway sampleGateway() {
        FakeWorldGateway gw = new FakeWorldGateway();
        FakeContainer src = TestData.chest("c-src", 0, 0, 64, 0, coal(10), iron(5));
        FakeContainer dst = TestData.chest("c-dst", 0, 1, 64, 0, coal(40), (ItemStackData) null);
        FakeContainer oven = new FakeContainer("m-oven", "multiblock", "Coke Oven", new Pos(0, 5, 64, 5))
            .machine(new MachineState(true, false, false, 0, 100, "", "idle", null));
        oven.parts.clear();
        oven.addPart(new PartInfo("c-ctrl", "Coke Oven", "controller"));
        oven.addSlot("c-ctrl", 0, Roles.INPUT, coal(10));
        oven.addSlot("c-ctrl", 1, Roles.OUTPUT, coke(8));
        gw.add(src)
            .add(dst)
            .add(oven);
        gw.markNotLoaded("c-gone");
        return gw;
    }

    private static final class FakeRegistry implements ApiRegistry {

        final Map<String, RawRpcMethod> methods = new LinkedHashMap<String, RawRpcMethod>();

        @Override
        public void register(String method, RawRpcMethod implementation) {
            methods.put(method, implementation);
        }
    }

    private static final class FakeContext implements RpcContext {

        @Override
        public String connectionId() {
            return "c1";
        }

        @Override
        public void notify(String method, JsonObject params) {}

        @Override
        public void onClose(Runnable callback) {}
    }

    private static void assertRpc(int expectedCode, Runnable action) {
        try {
            action.run();
            fail("expected RpcException " + expectedCode);
        } catch (RpcException ex) {
            assertEquals(expectedCode, ex.code);
        }
    }

    private static void expectTransferRpc(int code, ContainerApi api, String params) {
        assertRpc(code, () -> api.transfer(TestData.json(params)));
    }

    @Test
    public void invokesMethodsThroughRegistry() throws Exception {
        FakeRegistry registry = new FakeRegistry();
        ContainerApi api = new ContainerApi(sampleGateway(), ItemLookup.empty());
        api.register(registry);

        RpcContext ctx = new FakeContext();
        Object search = registry.methods.get("search")
            .invoke(TestData.json("{\"limit\":1}"), ctx);
        assertTrue(search instanceof JsonObject);
        assertEquals(
            1,
            ((JsonObject) search).getAsJsonArray("results")
                .size());
        assertEquals(
            "1",
            ((JsonObject) search).get("nextCursor")
                .getAsString());

        Object inspect = registry.methods.get("inspect")
            .invoke(TestData.json("{\"handle\":\"c-src\"}"), ctx);
        JsonObject inspectJson = (JsonObject) inspect;
        assertEquals(
            "c-src",
            inspectJson.get("handle")
                .getAsString());
        assertEquals(
            2,
            inspectJson.get("slotCount")
                .getAsInt());
        assertEquals(
            "minecraft:coal*10",
            inspectJson.getAsJsonArray("slots")
                .get(0)
                .getAsJsonObject()
                .get("item")
                .getAsString());

        Object transfer = registry.methods.get("transfer")
            .invoke(TestData.json("{\"from\":{\"handle\":\"c-src\"},\"to\":{\"handle\":\"c-dst\"}}"), ctx);
        assertEquals(
            15,
            ((JsonObject) transfer).get("moved")
                .getAsInt());
    }

    @Test
    public void searchAndInspectMapErrorsAndValidateParams() {
        ContainerApi api = new ContainerApi(sampleGateway(), ItemLookup.empty());
        assertEquals(
            3,
            api.search(new JsonObject())
                .getAsJsonArray("results")
                .size());
        assertTrue(
            api.inspect(TestData.json("{\"handle\":\"c-src\",\"nbt\":true}"))
                .has("slots"));

        assertRpc(-32602, () -> api.search(TestData.json("{\"kind\":\"bogus\"}")));
        assertRpc(-32602, () -> api.search(TestData.json("{\"limit\":0}")));
        assertRpc(-32602, () -> api.inspect(null));
        assertRpc(-32602, () -> api.inspect(new JsonObject()));
        assertRpc(-32602, () -> api.inspect(TestData.json("{\"handle\":\"\"}")));
        assertRpc(-32602, () -> api.inspect(TestData.json("{\"handle\":7}")));
        assertRpc(-32602, () -> api.inspect(TestData.json("{\"handle\":\"c-src\",\"nbt\":\"true\"}")));

        assertRpc(ErrorCodes.UNKNOWN_HANDLE, () -> api.inspect(TestData.json("{\"handle\":\"c-nope\"}")));
        assertRpc(ErrorCodes.NOT_LOADED, () -> api.inspect(TestData.json("{\"handle\":\"c-gone\"}")));
    }

    @Test
    public void transferParsesCountSelectorsAndDryRun() {
        ContainerApi api = new ContainerApi(sampleGateway(), ItemLookup.empty());
        JsonObject max = api.transfer(
            TestData.json("{\"from\":{\"handle\":\"c-src\"},\"to\":{\"handle\":\"c-dst\"},\"count\":\"max\"}"));
        assertEquals(
            15,
            max.get("moved")
                .getAsInt());
        assertFalse(
            max.get("dryRun")
                .getAsBoolean());
        JsonArray items = max.getAsJsonArray("items");
        assertEquals(2, items.size());
        assertEquals(
            "minecraft:coal",
            items.get(0)
                .getAsJsonObject()
                .get("item")
                .getAsString());
        assertEquals(
            10,
            items.get(0)
                .getAsJsonObject()
                .get("count")
                .getAsInt());
        assertEquals(
            "minecraft:iron_ingot",
            items.get(1)
                .getAsJsonObject()
                .get("item")
                .getAsString());
        assertEquals(
            5,
            items.get(1)
                .getAsJsonObject()
                .get("count")
                .getAsInt());
        assertEquals(
            64 - 50 + 64 - 5,
            max.get("toCapacityLeft")
                .getAsInt());

        ContainerApi filtered = new ContainerApi(sampleGateway(), ItemLookup.empty());
        JsonObject limited = filtered.transfer(
            TestData.json(
                "{\"from\":{\"handle\":\"c-src\"},\"to\":{\"handle\":\"c-dst\"},\"item\":\"minecraft:coal\",\"count\":6}"));
        assertEquals(
            6,
            limited.get("moved")
                .getAsInt());
        assertEquals(
            1,
            limited.getAsJsonArray("items")
                .size());
        assertEquals(
            6,
            limited.getAsJsonArray("items")
                .get(0)
                .getAsJsonObject()
                .get("count")
                .getAsInt());

        ContainerApi defaultCount = new ContainerApi(sampleGateway(), ItemLookup.empty());
        JsonObject allCoal = defaultCount.transfer(
            TestData
                .json("{\"from\":{\"handle\":\"c-src\"},\"to\":{\"handle\":\"c-dst\"},\"item\":\"minecraft:coal\"}"));
        assertEquals(
            10,
            allCoal.get("moved")
                .getAsInt());

        FakeWorldGateway dryGw = sampleGateway();
        ContainerApi dryApi = new ContainerApi(dryGw, ItemLookup.empty());
        JsonObject dry = dryApi
            .transfer(TestData.json("{\"from\":{\"handle\":\"c-src\"},\"to\":{\"handle\":\"c-dst\"},\"dryRun\":true}"));
        assertTrue(
            dry.get("dryRun")
                .getAsBoolean());
        assertEquals(
            15,
            dry.get("moved")
                .getAsInt());
        assertEquals(
            10,
            ((FakeContainer) dryGw.containers.get("c-src")).slots()
                .get(0)
                .get().count);

        ContainerApi slotApi = new ContainerApi(sampleGateway(), ItemLookup.empty());
        JsonObject slotMove = slotApi.transfer(
            TestData.json("{\"from\":{\"handle\":\"c-src\",\"slot\":1},\"to\":{\"handle\":\"c-dst\",\"slot\":1}}"));
        assertEquals(
            5,
            slotMove.get("moved")
                .getAsInt());
        assertEquals(
            "minecraft:iron_ingot",
            slotMove.getAsJsonArray("items")
                .get(0)
                .getAsJsonObject()
                .get("item")
                .getAsString());

        ContainerApi machineApi = new ContainerApi(sampleGateway(), ItemLookup.empty());
        JsonObject machineMove = machineApi.transfer(
            TestData.json("{\"from\":{\"handle\":\"m-oven\",\"role\":\"output\"},\"to\":{\"handle\":\"c-dst\"}}"));
        assertEquals(
            8,
            machineMove.get("moved")
                .getAsInt());
        assertEquals(
            "gregtech:coke",
            machineMove.getAsJsonArray("items")
                .get(0)
                .getAsJsonObject()
                .get("item")
                .getAsString());
        expectTransferRpc(-32602, machineApi, "{\"from\":{\"handle\":\"m-oven\"},\"to\":{\"handle\":\"c-dst\"}}");
        expectTransferRpc(
            -32602,
            machineApi,
            "{\"from\":{\"handle\":\"m-oven\",\"slot\":1},\"to\":{\"handle\":\"c-dst\"}}");
        expectTransferRpc(
            -32602,
            machineApi,
            "{\"from\":{\"handle\":\"m-oven\",\"role\":\"all\"},\"to\":{\"handle\":\"c-dst\"}}");
        expectTransferRpc(-32602, machineApi, "{\"from\":{\"handle\":\"c-src\"},\"to\":{\"handle\":\"m-oven\"}}");
        expectTransferRpc(
            -32602,
            machineApi,
            "{\"from\":{\"handle\":\"c-src\"},\"to\":{\"handle\":\"m-oven\",\"slot\":0}}");
    }

    @Test
    public void transferSupportsMachineOwnerPartSlotSelection() {
        ContainerApi api = new ContainerApi(sampleGateway(), ItemLookup.empty());
        JsonObject moved = api.transfer(
            TestData.json(
                "{\"from\":{\"handle\":\"m-oven\",\"owner\":\"c-ctrl\",\"slot\":1},\"to\":{\"handle\":\"c-dst\"}}"));
        assertEquals(
            8,
            moved.get("moved")
                .getAsInt());
        expectTransferRpc(
            -32602,
            api,
            "{\"from\":{\"handle\":\"m-oven\",\"owner\":\"\",\"slot\":1},\"to\":{\"handle\":\"c-dst\"}}");
        expectTransferRpc(
            -32602,
            api,
            "{\"from\":{\"handle\":\"m-oven\",\"owner\":\"c-nope\",\"slot\":1},\"to\":{\"handle\":\"c-dst\"}}");
        expectTransferRpc(
            -32602,
            api,
            "{\"from\":{\"handle\":\"c-src\",\"owner\":\"c-src\"},\"to\":{\"handle\":\"c-dst\"},\"fluid\":\"water\"}");
    }

    @Test
    public void transferMapsGatewayErrorsAndRejectsInvalidParams() {
        ContainerApi api = new ContainerApi(sampleGateway(), ItemLookup.empty());
        expectTransferRpc(
            ErrorCodes.UNKNOWN_HANDLE,
            api,
            "{\"from\":{\"handle\":\"c-nope\"},\"to\":{\"handle\":\"c-dst\"}}");
        expectTransferRpc(
            ErrorCodes.UNKNOWN_HANDLE,
            api,
            "{\"from\":{\"handle\":\"c-src\"},\"to\":{\"handle\":\"c-nope\"}}");
        expectTransferRpc(
            ErrorCodes.NOT_LOADED,
            api,
            "{\"from\":{\"handle\":\"c-gone\"},\"to\":{\"handle\":\"c-dst\"}}");
        expectTransferRpc(
            ErrorCodes.NOT_LOADED,
            api,
            "{\"from\":{\"handle\":\"c-src\"},\"to\":{\"handle\":\"c-gone\"}}");

        assertRpc(-32602, () -> api.transfer(null));
        assertRpc(-32602, () -> api.transfer(new JsonObject()));
        assertRpc(-32602, () -> api.transfer(TestData.json("{\"from\":{\"handle\":\"c-src\"}}")));
        assertRpc(-32602, () -> api.transfer(TestData.json("{\"to\":{\"handle\":\"c-dst\"}}")));
        expectTransferRpc(-32602, api, "{\"from\":\"c-src\",\"to\":{\"handle\":\"c-dst\"}}");
        expectTransferRpc(-32602, api, "{\"from\":{\"handle\":\"c-src\"},\"to\":3}");
        expectTransferRpc(-32602, api, "{\"from\":{},\"to\":{\"handle\":\"c-dst\"}}");
        expectTransferRpc(-32602, api, "{\"from\":{\"handle\":\"\"},\"to\":{\"handle\":\"c-dst\"}}");
        expectTransferRpc(-32602, api, "{\"from\":{\"handle\":5},\"to\":{\"handle\":\"c-dst\"}}");
        expectTransferRpc(
            -32602,
            api,
            "{\"from\":{\"handle\":\"c-src\",\"slot\":\"0\"},\"to\":{\"handle\":\"c-dst\"}}");
        expectTransferRpc(-32602, api, "{\"from\":{\"handle\":\"c-src\",\"slot\":1.5},\"to\":{\"handle\":\"c-dst\"}}");
        expectTransferRpc(-32602, api, "{\"from\":{\"handle\":\"c-src\",\"slot\":-1},\"to\":{\"handle\":\"c-dst\"}}");
        expectTransferRpc(-32602, api, "{\"from\":{\"handle\":\"c-src\",\"slot\":9},\"to\":{\"handle\":\"c-dst\"}}");
        expectTransferRpc(-32602, api, "{\"from\":{\"handle\":\"c-src\",\"role\":5},\"to\":{\"handle\":\"c-dst\"}}");
        expectTransferRpc(-32602, api, "{\"from\":{\"handle\":\"c-src\",\"role\":\"\"},\"to\":{\"handle\":\"c-dst\"}}");
        expectTransferRpc(
            -32602,
            api,
            "{\"from\":{\"handle\":\"c-src\",\"role\":\"bogus\"},\"to\":{\"handle\":\"c-dst\"}}");
        expectTransferRpc(-32602, api, "{\"from\":{\"handle\":\"c-src\"},\"to\":{\"handle\":\"c-dst\"},\"item\":5}");
        expectTransferRpc(
            -32602,
            api,
            "{\"from\":{\"handle\":\"c-src\"},\"to\":{\"handle\":\"c-dst\"},\"dryRun\":\"true\"}");
        expectTransferRpc(-32602, api, "{\"from\":{\"handle\":\"c-src\"},\"to\":{\"handle\":\"c-dst\"},\"dryRun\":1}");

        for (String count : Arrays.asList("\"all\"", "\"MAX\"", "0", "-1", "1.5", "true", "{}", "[]")) {
            expectTransferRpc(
                -32602,
                api,
                "{\"from\":{\"handle\":\"c-src\"},\"to\":{\"handle\":\"c-dst\"},\"count\":" + count + "}");
        }
    }
}
