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
import com.koracan.tea.model.MachineState;
import com.koracan.tea.model.Pos;
import com.koracan.tea.model.TeaException;
import com.koracan.tea.rpc.ApiRegistry;
import com.koracan.tea.rpc.RawRpcMethod;
import com.koracan.tea.rpc.RpcContext;
import com.koracan.tea.rpc.RpcException;

public class MachineCircuitServiceTest {

    private static final class Fixture {

        final FakeWorldGateway gateway = new FakeWorldGateway();
        final FakeCircuitSlot furnaceCircuit;
        final FakeCircuitSlot busCircuit0;
        final FakeCircuitSlot busCircuit1;

        Fixture() {
            FakeContainer furnace = new FakeContainer(
                "m-furnace",
                "machine",
                "Electric Furnace",
                new Pos(0, 10, 64, 20)).machine(new MachineState(true, false, false, 0, 100, "", "idle", null));
            furnaceCircuit = new FakeCircuitSlot("c-furnace", 4, "controller circuit", 0);
            furnace.addCircuit(furnaceCircuit);

            FakeContainer oven = new FakeContainer("m-oven", "multiblock", "Large Oven", new Pos(0, 20, 64, 20))
                .machine(new MachineState(true, false, false, 0, 100, "", "idle", null));
            busCircuit0 = new FakeCircuitSlot("c-bus0", 9, "input bus 0 circuit", 1);
            busCircuit1 = new FakeCircuitSlot("c-bus1", 9, "input bus 1 circuit", 2);
            oven.addCircuit(busCircuit0)
                .addCircuit(busCircuit1);

            FakeContainer chest = TestData
                .chest("c-chest", 0, 0, 64, 0, TestData.stack("minecraft:coal", 0, 1, "Coal"));
            gateway.add(furnace)
                .add(oven)
                .add(chest);
            gateway.markNotLoaded("m-gone");
        }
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

    private static void assertTea(int expectedCode, Runnable action) {
        try {
            action.run();
            fail("expected TeaException " + expectedCode);
        } catch (TeaException ex) {
            assertEquals(expectedCode, ex.code);
        }
    }

    @Test
    public void apiRegistersMachineCircuitMethods() throws Exception {
        FakeRegistry registry = new FakeRegistry();
        Fixture world = new Fixture();
        MachineCircuitApi api = new MachineCircuitApi(world.gateway);
        api.register(registry);
        assertEquals(
            new java.util.HashSet<String>(Arrays.asList("machine.circuit.get", "machine.circuit.set")),
            registry.methods.keySet());

        RpcContext ctx = new FakeContext();
        Object get = registry.methods.get("machine.circuit.get")
            .invoke(TestData.json("{\"handle\":\"m-furnace\"}"), ctx);
        assertTrue(get instanceof JsonObject);
        assertEquals(
            0,
            ((JsonObject) get).getAsJsonArray("circuits")
                .get(0)
                .getAsJsonObject()
                .get("circuit")
                .getAsInt());

        Object set = registry.methods.get("machine.circuit.set")
            .invoke(TestData.json("{\"handle\":\"m-furnace\",\"circuit\":7}"), ctx);
        assertEquals(
            7,
            ((JsonObject) set).getAsJsonArray("circuits")
                .get(0)
                .getAsJsonObject()
                .get("circuit")
                .getAsInt());
    }

    @Test
    public void getListsCircuitsAndFiltersByOwner() {
        Fixture world = new Fixture();
        MachineCircuitService service = new MachineCircuitService(world.gateway);

        JsonObject furnace = service.get(TestData.json("{\"handle\":\"m-furnace\"}"));
        assertEquals(
            "m-furnace",
            furnace.get("handle")
                .getAsString());
        JsonArray circuits = furnace.getAsJsonArray("circuits");
        assertEquals(1, circuits.size());
        JsonObject circuit = circuits.get(0)
            .getAsJsonObject();
        assertEquals(
            "c-furnace",
            circuit.get("owner")
                .getAsString());
        assertEquals(
            4,
            circuit.get("index")
                .getAsInt());
        assertEquals(
            "controller circuit",
            circuit.get("label")
                .getAsString());
        assertEquals(
            0,
            circuit.get("circuit")
                .getAsInt());
        assertEquals(
            24,
            circuit.get("maxCircuit")
                .getAsInt());

        JsonObject filtered = service.get(TestData.json("{\"handle\":\"m-oven\",\"owner\":\"c-bus1\"}"));
        JsonArray filteredCircuits = filtered.getAsJsonArray("circuits");
        assertEquals(1, filteredCircuits.size());
        assertEquals(
            "c-bus1",
            filteredCircuits.get(0)
                .getAsJsonObject()
                .get("owner")
                .getAsString());

        JsonObject chest = service.get(TestData.json("{\"handle\":\"c-chest\"}"));
        assertEquals(
            0,
            chest.getAsJsonArray("circuits")
                .size());
    }

    @Test
    public void setUpdatesSingleMachineCircuitAndClears() {
        Fixture world = new Fixture();
        MachineCircuitService service = new MachineCircuitService(world.gateway);

        JsonObject updated = service.set(TestData.json("{\"handle\":\"m-furnace\",\"circuit\":3}"));
        assertEquals(
            3,
            updated.getAsJsonArray("circuits")
                .get(0)
                .getAsJsonObject()
                .get("circuit")
                .getAsInt());
        assertEquals(3, world.furnaceCircuit.circuit);
        assertEquals(1, world.furnaceCircuit.setCalls);

        JsonObject cleared = service.set(TestData.json("{\"handle\":\"m-furnace\",\"circuit\":0}"));
        assertEquals(
            0,
            cleared.getAsJsonArray("circuits")
                .get(0)
                .getAsJsonObject()
                .get("circuit")
                .getAsInt());
        assertEquals(0, world.furnaceCircuit.circuit);
        assertEquals(2, world.furnaceCircuit.setCalls);
    }

    @Test
    public void setMultiblockCircuitRequiresOwnerWhenAmbiguous() {
        Fixture world = new Fixture();
        MachineCircuitService service = new MachineCircuitService(world.gateway);

        try {
            service.set(TestData.json("{\"handle\":\"m-oven\",\"circuit\":5}"));
            fail("expected ambiguous circuit owner error");
        } catch (RpcException ex) {
            assertEquals(-32602, ex.code);
            assertTrue(
                ex.getMessage()
                    .contains("owner"));
        }
        assertEquals(0, world.busCircuit0.setCalls);
        assertEquals(0, world.busCircuit1.setCalls);

        JsonObject updated = service.set(TestData.json("{\"handle\":\"m-oven\",\"owner\":\"c-bus1\",\"circuit\":12}"));
        JsonArray circuits = updated.getAsJsonArray("circuits");
        assertEquals(2, circuits.size());
        JsonObject bus0 = circuits.get(0)
            .getAsJsonObject();
        JsonObject bus1 = circuits.get(1)
            .getAsJsonObject();
        assertEquals(
            "c-bus0",
            bus0.get("owner")
                .getAsString());
        assertEquals(
            1,
            bus0.get("circuit")
                .getAsInt());
        assertEquals(
            "c-bus1",
            bus1.get("owner")
                .getAsString());
        assertEquals(
            12,
            bus1.get("circuit")
                .getAsInt());
        assertEquals(1, world.busCircuit0.circuit);
        assertEquals(12, world.busCircuit1.circuit);
        assertEquals(0, world.busCircuit0.setCalls);
        assertEquals(1, world.busCircuit1.setCalls);
    }

    @Test
    public void circuitOperationsMapErrorsAndValidateParameters() {
        Fixture world = new Fixture();
        MachineCircuitService service = new MachineCircuitService(world.gateway);

        assertTea(ErrorCodes.UNSUPPORTED, () -> service.set(TestData.json("{\"handle\":\"c-chest\",\"circuit\":1}")));
        assertTea(ErrorCodes.UNKNOWN_HANDLE, () -> service.get(TestData.json("{\"handle\":\"m-nope\"}")));
        assertTea(ErrorCodes.NOT_LOADED, () -> service.get(TestData.json("{\"handle\":\"m-gone\"}")));
        assertTea(ErrorCodes.UNKNOWN_HANDLE, () -> service.set(TestData.json("{\"handle\":\"m-nope\",\"circuit\":1}")));
        assertRpc(-32602, () -> service.get(TestData.json("{}")));
        assertRpc(-32602, () -> service.get(TestData.json("{\"handle\":\"\"}")));
        assertRpc(-32602, () -> service.get(TestData.json("{\"handle\":5}")));
        assertRpc(-32602, () -> service.get(TestData.json("{\"handle\":\"m-oven\",\"owner\":\"\"}")));
        assertRpc(-32602, () -> service.get(TestData.json("{\"handle\":\"m-oven\",\"owner\":\"c-nope\"}")));
        assertRpc(-32602, () -> service.get(TestData.json("{\"handle\":\"c-chest\",\"owner\":\"c-chest\"}")));
        assertRpc(-32602, () -> service.get(TestData.json("{\"handle\":\"m-furnace\",\"owner\":7}")));

        assertRpc(-32602, () -> service.set(TestData.json("{\"handle\":\"m-furnace\"}")));
        assertRpc(-32602, () -> service.set(TestData.json("{\"handle\":\"m-furnace\",\"circuit\":null}")));
        assertRpc(-32602, () -> service.set(TestData.json("{\"handle\":\"m-furnace\",\"circuit\":\"1\"}")));
        assertRpc(-32602, () -> service.set(TestData.json("{\"handle\":\"m-furnace\",\"circuit\":1.5}")));
        assertRpc(-32602, () -> service.set(TestData.json("{\"handle\":\"m-furnace\",\"circuit\":-1}")));
        assertRpc(-32602, () -> service.set(TestData.json("{\"handle\":\"m-furnace\",\"circuit\":25}")));
        assertRpc(
            -32602,
            () -> service.set(TestData.json("{\"handle\":\"m-oven\",\"owner\":\"c-nope\",\"circuit\":1}")));
        assertEquals(0, world.furnaceCircuit.setCalls);

        world.furnaceCircuit.maxCircuit(8);
        assertRpc(-32602, () -> service.set(TestData.json("{\"handle\":\"m-furnace\",\"circuit\":9}")));
        assertEquals(0, world.furnaceCircuit.setCalls);

        world.furnaceCircuit.failOnSet(new IllegalStateException("boom"));
        assertTea(ErrorCodes.INTERNAL, () -> service.set(TestData.json("{\"handle\":\"m-furnace\",\"circuit\":2}")));
    }

    @Test
    public void apiMapsTeaExceptionsToRpcExceptions() {
        Fixture world = new Fixture();
        MachineCircuitApi api = new MachineCircuitApi(world.gateway);
        assertRpc(ErrorCodes.UNSUPPORTED, () -> api.set(TestData.json("{\"handle\":\"c-chest\",\"circuit\":1}")));
        assertRpc(ErrorCodes.NOT_LOADED, () -> api.get(TestData.json("{\"handle\":\"m-gone\"}")));
        try {
            new MachineCircuitApi((MachineCircuitService) null);
            fail("expected null service rejection");
        } catch (IllegalArgumentException expected) {
            assertFalse(
                expected.getMessage()
                    .isEmpty());
        }
    }
}
