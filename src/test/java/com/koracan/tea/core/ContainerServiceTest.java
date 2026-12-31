package com.koracan.tea.core;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import org.junit.Test;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.koracan.tea.model.ContainerRef;
import com.koracan.tea.model.ErrorCodes;
import com.koracan.tea.model.ItemLookup;
import com.koracan.tea.model.ItemStackData;
import com.koracan.tea.model.MachineState;
import com.koracan.tea.model.PartInfo;
import com.koracan.tea.model.Pos;
import com.koracan.tea.model.Roles;
import com.koracan.tea.rpc.RpcException;

public class ContainerServiceTest {

    private static ItemStackData coal(int count) {
        return TestData.stack("minecraft:coal", 0, count, "Coal");
    }

    private static ItemStackData charcoal(int count) {
        return TestData.stack("minecraft:coal", 1, count, "Charcoal");
    }

    private static ItemStackData iron(int count) {
        return TestData.stack("minecraft:iron_ingot", 0, count, "Iron Ingot");
    }

    private static ItemStackData coke(int count) {
        return TestData.stack("gregtech:coke", 0, count, "Coke");
    }

    private static JsonObject extraFluids() {
        JsonObject extra = new JsonObject();
        JsonArray fluids = new JsonArray();
        JsonObject fluid = new JsonObject();
        fluid.addProperty("fluid", "steam");
        fluid.addProperty("amount", 100);
        fluid.addProperty("capacity", 1000);
        fluids.add(fluid);
        extra.add("fluids", fluids);
        return extra;
    }

    private static FakeWorldGateway sampleGateway() {
        FakeWorldGateway gw = new FakeWorldGateway();
        FakeContainer barrel = new FakeContainer("c-c", "container", "Barrel", new Pos(-1, 0, 0, 0));
        barrel.addSlot("c-c", 0, Roles.STORAGE, TestData.stack("minecraft:dirt", 0, 3, "Dirt"));
        FakeContainer chestB = TestData.chest("c-b", 0, 5, 64, 20, coal(10), coal(10), charcoal(4));
        FakeContainer chestA = TestData.chest("c-a", 0, 10, 64, 20, coal(32), iron(5));
        FakeContainer oven = new FakeContainer("m-oven", "multiblock", "Coke Oven", new Pos(0, 10, 64, 21))
            .machine(new MachineState(true, false, false, 0, 200, "", "idle", extraFluids()));
        oven.parts.clear();
        oven.addPart(new PartInfo("c-ctrl", "Coke Oven", "controller"));
        oven.addPart(new PartInfo("c-hatch", "Coke Oven Hatch", "hatch"));
        oven.addSlot("c-ctrl", 0, Roles.INPUT, coal(8));
        oven.addSlot("c-ctrl", 1, Roles.OUTPUT, coke(16));
        FakeContainer furnace = new FakeContainer("m-furnace", "machine", "Electric Furnace", new Pos(1, 100, 70, -5))
            .machine(new MachineState(true, true, true, 40, 100, "", "running", null));
        furnace.addSlot("c-furn", 0, Roles.INPUT, coal(5));
        furnace.addSlot("c-furn", 1, Roles.OUTPUT, iron(2));
        gw.add(barrel)
            .add(chestB)
            .add(chestA)
            .add(oven)
            .add(furnace);
        return gw;
    }

    private static List<String> handles(JsonObject result) {
        List<String> out = new ArrayList<String>();
        for (JsonElement element : result.getAsJsonArray("results")) {
            out.add(
                element.getAsJsonObject()
                    .get("handle")
                    .getAsString());
        }
        return out;
    }

    private static List<JsonObject> results(JsonObject result) {
        List<JsonObject> out = new ArrayList<JsonObject>();
        for (JsonElement element : result.getAsJsonArray("results")) {
            out.add(element.getAsJsonObject());
        }
        return out;
    }

    private static FakeWorldGateway refGateway(int count) {
        FakeWorldGateway gw = new FakeWorldGateway();
        for (int i = 0; i < count; i++) {
            String handle = String.format("c-%03d", i);
            gw.addRef(new ContainerRef(handle, "chest", "Chest " + i, new Pos(0, i, 64, 0), null));
        }
        return gw;
    }

    private static void assertRpcInvalid(Runnable action) {
        try {
            action.run();
            fail("expected RpcException -32602");
        } catch (RpcException ex) {
            assertEquals(-32602, ex.code);
        }
    }

    @Test
    public void searchSortsAndFiltersByKindDimNameBox() {
        ContainerApi service = new ContainerApi(sampleGateway(), ItemLookup.empty());
        JsonObject all = service.search(new JsonObject());
        assertEquals(Arrays.asList("c-c", "c-b", "c-a", "m-oven", "m-furnace"), handles(all));
        assertFalse(all.has("nextCursor"));

        JsonObject first = results(all).get(0);
        assertEquals(
            "container",
            first.get("kind")
                .getAsString());
        assertEquals(
            "Barrel",
            first.get("name")
                .getAsString());
        assertEquals(
            -1,
            first.getAsJsonObject("pos")
                .get("dim")
                .getAsInt());
        assertFalse(first.has("machine"));
        assertFalse(first.has("matches"));
        assertFalse(first.has("items"));

        JsonObject ovenJson = results(all).get(3);
        assertEquals(
            "m-oven",
            ovenJson.get("handle")
                .getAsString());
        JsonObject ovenMachine = ovenJson.getAsJsonObject("machine");
        assertTrue(
            ovenMachine.get("formed")
                .getAsBoolean());
        assertFalse(
            ovenMachine.get("running")
                .getAsBoolean());
        assertEquals(
            "idle",
            ovenMachine.get("reason")
                .getAsString());
        assertEquals(
            "steam",
            ovenMachine.getAsJsonObject("extra")
                .getAsJsonArray("fluids")
                .get(0)
                .getAsJsonObject()
                .get("fluid")
                .getAsString());

        JsonObject furnaceJson = results(all).get(4);
        JsonObject furnaceMachine = furnaceJson.getAsJsonObject("machine");
        assertTrue(
            furnaceMachine.get("running")
                .getAsBoolean());
        assertEquals(
            40,
            furnaceMachine.get("progress")
                .getAsInt());
        assertEquals(
            100,
            furnaceMachine.get("maxProgress")
                .getAsInt());
        assertEquals(
            "running",
            furnaceMachine.get("reason")
                .getAsString());

        assertEquals(Arrays.asList("c-b", "c-a"), handles(service.search(TestData.json("{\"kind\":\"chest\"}"))));
        assertEquals(Arrays.asList("m-oven"), handles(service.search(TestData.json("{\"kind\":\"multiblock\"}"))));
        assertEquals(Arrays.asList("m-furnace"), handles(service.search(TestData.json("{\"kind\":\"machine\"}"))));
        assertEquals(Arrays.asList("c-c"), handles(service.search(TestData.json("{\"kind\":\"container\"}"))));
        assertEquals(5, results(service.search(TestData.json("{\"kind\":\"any\"}"))).size());

        assertEquals(Arrays.asList("c-b", "c-a", "m-oven"), handles(service.search(TestData.json("{\"dim\":0}"))));
        assertEquals(Arrays.asList("c-c"), handles(service.search(TestData.json("{\"dim\":-1}"))));
        assertTrue(results(service.search(TestData.json("{\"dim\":5}"))).isEmpty());

        assertEquals(
            Arrays.asList("c-a", "m-oven"),
            handles(service.search(TestData.json("{\"box\":{\"min\":[10,64,20],\"max\":[10,64,21]}}"))));
        assertEquals(
            Arrays.asList("c-b"),
            handles(service.search(TestData.json("{\"box\":{\"min\":[5,64,20],\"max\":[5,64,20]}}"))));
        assertEquals(
            Arrays.asList("m-furnace"),
            handles(service.search(TestData.json("{\"box\":{\"min\":[100,0,-100],\"max\":[100,999,100]}}"))));

        assertEquals(Arrays.asList("m-oven"), handles(service.search(TestData.json("{\"name\":\"coke\"}"))));
        assertEquals(Arrays.asList("c-b", "c-a"), handles(service.search(TestData.json("{\"name\":\"CHEST\"}"))));
        assertEquals(Arrays.asList("m-furnace"), handles(service.search(TestData.json("{\"name\":\"furn\"}"))));
        assertEquals(Arrays.asList("c-c"), handles(service.search(TestData.json("{\"name\":\"BARREL\"}"))));
        assertTrue(results(service.search(TestData.json("{\"name\":\"zzz\"}"))).isEmpty());

        assertEquals(
            Arrays.asList("c-a"),
            handles(
                service.search(
                    TestData.json(
                        "{\"kind\":\"chest\",\"dim\":0,\"name\":\"chest\",\"box\":{\"min\":[10,0,0],\"max\":[10,64,20]}}"))));
    }

    @Test
    public void searchSortsByHandleForEqualPositions() {
        FakeWorldGateway gw = new FakeWorldGateway();
        gw.addRef(new ContainerRef("c-z", "chest", "Tie", new Pos(0, 1, 2, 3), null));
        gw.addRef(new ContainerRef("c-a", "chest", "Tie", new Pos(0, 1, 2, 3), null));
        gw.addRef(new ContainerRef("c-m", "chest", "Tie", new Pos(0, 1, 2, 3), null));
        ContainerApi service = new ContainerApi(gw, ItemLookup.empty());
        assertEquals(Arrays.asList("c-a", "c-m", "c-z"), handles(service.search(new JsonObject())));
    }

    @Test
    public void searchItemFilterAggregatesMatchesAndMatchesNbtIdentity() {
        ContainerApi service = new ContainerApi(sampleGateway(), ItemLookup.empty());
        JsonObject result = service.search(TestData.json("{\"item\":\"coal\"}"));
        assertEquals(Arrays.asList("c-b", "c-a", "m-oven", "m-furnace"), handles(result));
        List<JsonObject> entries = results(result);

        JsonObject chestB = entries.get(0);
        assertFalse(chestB.has("items"));
        JsonArray matchesB = chestB.getAsJsonArray("matches");
        assertEquals(2, matchesB.size());
        JsonObject coalB = matchesB.get(0)
            .getAsJsonObject();
        assertEquals(
            "minecraft:coal",
            coalB.get("item")
                .getAsString());
        assertEquals(
            20,
            coalB.get("count")
                .getAsInt());
        assertFalse(coalB.has("meta"));
        JsonObject charcoalB = matchesB.get(1)
            .getAsJsonObject();
        assertEquals(
            "minecraft:coal",
            charcoalB.get("item")
                .getAsString());
        assertEquals(
            1,
            charcoalB.get("meta")
                .getAsInt());
        assertEquals(
            4,
            charcoalB.get("count")
                .getAsInt());

        JsonObject chestA = entries.get(1);
        assertEquals(
            1,
            chestA.getAsJsonArray("matches")
                .size());
        assertEquals(
            32,
            chestA.getAsJsonArray("matches")
                .get(0)
                .getAsJsonObject()
                .get("count")
                .getAsInt());
        assertEquals(
            8,
            entries.get(2)
                .getAsJsonArray("matches")
                .get(0)
                .getAsJsonObject()
                .get("count")
                .getAsInt());
        assertEquals(
            5,
            entries.get(3)
                .getAsJsonArray("matches")
                .get(0)
                .getAsJsonObject()
                .get("count")
                .getAsInt());

        JsonObject ironResult = service.search(TestData.json("{\"item\":\"iron\"}"));
        assertEquals(Arrays.asList("c-a", "m-furnace"), handles(ironResult));
        assertEquals(
            5,
            results(ironResult).get(0)
                .getAsJsonArray("matches")
                .get(0)
                .getAsJsonObject()
                .get("count")
                .getAsInt());
        assertEquals(
            2,
            results(ironResult).get(1)
                .getAsJsonArray("matches")
                .get(0)
                .getAsJsonObject()
                .get("count")
                .getAsInt());

        JsonObject cokeResult = service.search(TestData.json("{\"item\":\"gregtech:coke\"}"));
        assertEquals(Arrays.asList("m-oven"), handles(cokeResult));
        assertEquals(
            16,
            results(cokeResult).get(0)
                .getAsJsonArray("matches")
                .get(0)
                .getAsJsonObject()
                .get("count")
                .getAsInt());

        JsonObject noneResult = service.search(TestData.json("{\"item\":\"nothing-matches\"}"));
        assertTrue(results(noneResult).isEmpty());
        assertFalse(noneResult.has("nextCursor"));
    }

    @Test
    public void searchSummaryAggregatesAllItems() {
        ContainerApi service = new ContainerApi(sampleGateway(), ItemLookup.empty());
        JsonObject result = service.search(TestData.json("{\"item\":\"coal\",\"summary\":true}"));
        List<JsonObject> entries = results(result);
        JsonObject oven = entries.get(2);
        assertTrue(oven.has("matches"));
        JsonArray ovenItems = oven.getAsJsonArray("items");
        assertEquals(2, ovenItems.size());
        assertEquals(
            "gregtech:coke",
            ovenItems.get(0)
                .getAsJsonObject()
                .get("item")
                .getAsString());
        assertEquals(
            16,
            ovenItems.get(0)
                .getAsJsonObject()
                .get("count")
                .getAsInt());
        assertEquals(
            "minecraft:coal",
            ovenItems.get(1)
                .getAsJsonObject()
                .get("item")
                .getAsString());
        assertEquals(
            8,
            ovenItems.get(1)
                .getAsJsonObject()
                .get("count")
                .getAsInt());

        JsonObject all = service.search(TestData.json("{\"summary\":true}"));
        assertEquals(5, results(all).size());
        JsonObject barrel = results(all).get(0);
        assertFalse(barrel.has("matches"));
        assertEquals(
            3,
            barrel.getAsJsonArray("items")
                .get(0)
                .getAsJsonObject()
                .get("count")
                .getAsInt());
        JsonObject chestB = results(all).get(1);
        JsonArray chestBItems = chestB.getAsJsonArray("items");
        assertEquals(2, chestBItems.size());
        assertEquals(
            20,
            chestBItems.get(0)
                .getAsJsonObject()
                .get("count")
                .getAsInt());
        assertEquals(
            4,
            chestBItems.get(1)
                .getAsJsonObject()
                .get("count")
                .getAsInt());
        JsonObject furnace = results(all).get(4);
        JsonArray furnaceItems = furnace.getAsJsonArray("items");
        assertEquals(2, furnaceItems.size());
        assertEquals(
            "minecraft:coal",
            furnaceItems.get(0)
                .getAsJsonObject()
                .get("item")
                .getAsString());
        assertEquals(
            "minecraft:iron_ingot",
            furnaceItems.get(1)
                .getAsJsonObject()
                .get("item")
                .getAsString());

        FakeWorldGateway gw = sampleGateway();
        FakeContainer empty = TestData.chest("c-empty", 0, 0, 0, 0, (ItemStackData) null, (ItemStackData) null)
            .partKind("chest");
        empty.name = "Empty Chest";
        gw.add(empty);
        ContainerApi withEmpty = new ContainerApi(gw, ItemLookup.empty());
        JsonObject emptyResult = withEmpty.search(TestData.json("{\"name\":\"Empty Chest\",\"summary\":true}"));
        assertEquals(1, results(emptyResult).size());
        assertEquals(
            0,
            results(emptyResult).get(0)
                .getAsJsonArray("items")
                .size());
    }

    @Test
    public void searchSkipsUnopenableContainersForItemFilterAndSummary() {
        FakeWorldGateway gw = sampleGateway();
        gw.addRef(new ContainerRef("c-vanished", "chest", "Vanished", new Pos(0, 1, 1, 1), null));
        ContainerApi service = new ContainerApi(gw, ItemLookup.empty());
        JsonObject itemResult = service.search(TestData.json("{\"item\":\"coal\"}"));
        assertEquals(Arrays.asList("c-b", "c-a", "m-oven", "m-furnace"), handles(itemResult));
        JsonObject summaryResult = service.search(TestData.json("{\"name\":\"Vanished\",\"summary\":true}"));
        assertEquals(Arrays.asList("c-vanished"), handles(summaryResult));
        assertEquals(
            0,
            results(summaryResult).get(0)
                .getAsJsonArray("items")
                .size());
    }

    @Test
    public void searchPaginationAndLimitCap() {
        ContainerApi service = new ContainerApi(refGateway(5), ItemLookup.empty());
        JsonObject page1 = service.search(TestData.json("{\"limit\":2}"));
        assertEquals(Arrays.asList("c-000", "c-001"), handles(page1));
        assertEquals(
            "2",
            page1.get("nextCursor")
                .getAsString());

        JsonObject page2 = service.search(TestData.json("{\"limit\":2,\"cursor\":\"2\"}"));
        assertEquals(Arrays.asList("c-002", "c-003"), handles(page2));
        assertEquals(
            "4",
            page2.get("nextCursor")
                .getAsString());

        JsonObject page3 = service.search(TestData.json("{\"limit\":2,\"cursor\":\"4\"}"));
        assertEquals(Arrays.asList("c-004"), handles(page3));
        assertFalse(page3.has("nextCursor"));

        JsonObject beyond = service.search(TestData.json("{\"cursor\":\"10\"}"));
        assertTrue(results(beyond).isEmpty());
        assertFalse(beyond.has("nextCursor"));

        JsonObject leadingZero = service.search(TestData.json("{\"limit\":2,\"cursor\":\"02\"}"));
        assertEquals(Arrays.asList("c-002", "c-003"), handles(leadingZero));
        assertEquals(
            "4",
            leadingZero.get("nextCursor")
                .getAsString());

        ContainerApi many = new ContainerApi(refGateway(205), ItemLookup.empty());
        JsonObject maxPage = many.search(TestData.json("{\"limit\":999}"));
        assertEquals(200, results(maxPage).size());
        assertEquals(
            "200",
            maxPage.get("nextCursor")
                .getAsString());
        JsonObject tail = many.search(TestData.json("{\"limit\":500,\"cursor\":\"200\"}"));
        assertEquals(5, results(tail).size());
        assertFalse(tail.has("nextCursor"));

        ContainerApi sixty = new ContainerApi(refGateway(60), ItemLookup.empty());
        JsonObject defaults = sixty.search(new JsonObject());
        assertEquals(50, results(defaults).size());
        assertEquals(
            "50",
            defaults.get("nextCursor")
                .getAsString());

        JsonObject nullParams = service.search(null);
        assertEquals(5, results(nullParams).size());
    }

    @Test
    public void searchRejectsInvalidParameters() {
        ContainerApi service = new ContainerApi(sampleGateway(), ItemLookup.empty());
        List<String> invalid = Arrays.asList(
            "{\"kind\":\"foo\"}",
            "{\"kind\":\"\"}",
            "{\"kind\":5}",
            "{\"dim\":\"0\"}",
            "{\"dim\":1.5}",
            "{\"dim\":true}",
            "{\"box\":\"x\"}",
            "{\"box\":{\"max\":[1,1,1]}}",
            "{\"box\":{\"min\":[1,1],\"max\":[1,1,1]}}",
            "{\"box\":{\"min\":[1,\"a\",1],\"max\":[1,1,1]}}",
            "{\"box\":{\"min\":[2,0,0],\"max\":[1,0,0]}}",
            "{\"item\":5}",
            "{\"name\":5}",
            "{\"summary\":\"true\"}",
            "{\"summary\":1}",
            "{\"limit\":0}",
            "{\"limit\":-1}",
            "{\"limit\":\"10\"}",
            "{\"limit\":1.5}",
            "{\"limit\":true}",
            "{\"cursor\":\"abc\"}",
            "{\"cursor\":\"-1\"}",
            "{\"cursor\":\"\"}",
            "{\"cursor\":\" 1\"}",
            "{\"cursor\":3}",
            "{\"cursor\":\"99999999999999999999\"}",
            "{\"cursor\":\"3000000000\"}");
        for (String json : invalid) {
            assertRpcInvalid(() -> service.search(TestData.json(json)));
        }
    }

    @Test
    public void inspectShapeAndNbtFlag() {
        FakeWorldGateway gw = new FakeWorldGateway();
        FakeContainer chest = new FakeContainer("c-nbt", "chest", "Chest", new Pos(0, 1, 2, 3)).partKind("chest");
        FakeSlot stacked = new FakeSlot(
            "c-nbt",
            0,
            Roles.STORAGE,
            TestData.nbtStack("minecraft:coal", 3, "Special Coal", "digest-1"));
        FakeSlot empty = new FakeSlot("c-nbt", 1, Roles.STORAGE, null);
        FakeSlot locked = new FakeSlot("c-nbt", 2, Roles.STORAGE, null).insertable(false);
        locked.label("Locked Slot");
        chest.addSlot(stacked)
            .addSlot(empty)
            .addSlot(locked);
        FakeContainer oven = new FakeContainer("m-oven", "multiblock", "Coke Oven", new Pos(0, 10, 64, 21))
            .machine(new MachineState(true, false, false, 0, 200, "", "idle", extraFluids()));
        oven.parts.clear();
        oven.addPart(new PartInfo("c-ctrl", "Coke Oven", "controller"));
        oven.addPart(new PartInfo("c-hatch", "Coke Oven Hatch", "hatch"));
        oven.addSlot("c-ctrl", 0, Roles.INPUT, coal(8));
        oven.addSlot("c-ctrl", 1, Roles.OUTPUT, coke(16));
        gw.add(chest)
            .add(oven);
        gw.markNotLoaded("c-gone");
        ContainerApi service = new ContainerApi(gw, ItemLookup.empty());

        JsonObject compact = service.inspect(TestData.json("{\"handle\":\"c-nbt\"}"));
        assertEquals(
            "c-nbt",
            compact.get("handle")
                .getAsString());
        assertEquals(
            "chest",
            compact.get("kind")
                .getAsString());
        assertEquals(
            "Chest",
            compact.get("name")
                .getAsString());
        assertEquals(
            0,
            compact.getAsJsonObject("pos")
                .get("dim")
                .getAsInt());
        assertEquals(
            1,
            compact.getAsJsonObject("pos")
                .get("x")
                .getAsInt());
        assertEquals(
            2,
            compact.getAsJsonObject("pos")
                .get("y")
                .getAsInt());
        assertEquals(
            3,
            compact.getAsJsonObject("pos")
                .get("z")
                .getAsInt());
        assertFalse(compact.has("machine"));
        assertEquals(
            1,
            compact.getAsJsonArray("parts")
                .size());
        JsonObject part = compact.getAsJsonArray("parts")
            .get(0)
            .getAsJsonObject();
        assertEquals(
            "c-nbt",
            part.get("handle")
                .getAsString());
        assertEquals(
            "Chest",
            part.get("name")
                .getAsString());
        assertEquals(
            "chest",
            part.get("kind")
                .getAsString());

        JsonArray slots = compact.getAsJsonArray("slots");
        assertEquals(3, slots.size());
        JsonObject slot0 = slots.get(0)
            .getAsJsonObject();
        assertEquals(
            "c-nbt",
            slot0.get("owner")
                .getAsString());
        assertEquals(
            0,
            slot0.get("index")
                .getAsInt());
        assertEquals(
            "storage",
            slot0.get("role")
                .getAsString());
        assertEquals(
            "storage 0",
            slot0.get("label")
                .getAsString());
        assertEquals(
            64,
            slot0.get("capacity")
                .getAsInt());
        assertTrue(
            slot0.get("canInsert")
                .getAsBoolean());
        assertTrue(
            slot0.get("canExtract")
                .getAsBoolean());
        JsonObject item = slot0.getAsJsonObject("item");
        assertEquals(
            "minecraft:coal",
            item.get("item")
                .getAsString());
        assertEquals(
            3,
            item.get("count")
                .getAsInt());
        assertEquals(
            "Special Coal",
            item.get("display")
                .getAsString());
        assertEquals(
            "digest-1",
            item.get("nbtDigest")
                .getAsString());
        assertFalse(item.has("nbt"));
        JsonObject slot1 = slots.get(1)
            .getAsJsonObject();
        assertFalse(slot1.has("item"));
        assertEquals(
            1,
            slot1.get("index")
                .getAsInt());
        JsonObject slot2 = slots.get(2)
            .getAsJsonObject();
        assertFalse(
            slot2.get("canInsert")
                .getAsBoolean());
        assertEquals(
            "Locked Slot",
            slot2.get("label")
                .getAsString());

        JsonObject full = service.inspect(TestData.json("{\"handle\":\"c-nbt\",\"nbt\":true}"));
        JsonObject fullItem = full.getAsJsonArray("slots")
            .get(0)
            .getAsJsonObject()
            .getAsJsonObject("item");
        assertEquals(
            3,
            fullItem.getAsJsonObject("nbt")
                .get("level")
                .getAsInt());

        JsonObject machine = service.inspect(TestData.json("{\"handle\":\"m-oven\"}"));
        assertEquals(
            "multiblock",
            machine.get("kind")
                .getAsString());
        assertTrue(
            machine.getAsJsonObject("machine")
                .get("formed")
                .getAsBoolean());
        assertEquals(
            "idle",
            machine.getAsJsonObject("machine")
                .get("reason")
                .getAsString());
        assertEquals(
            2,
            machine.getAsJsonArray("parts")
                .size());
        assertEquals(
            "c-hatch",
            machine.getAsJsonArray("parts")
                .get(1)
                .getAsJsonObject()
                .get("handle")
                .getAsString());
        JsonArray machineSlots = machine.getAsJsonArray("slots");
        assertEquals(2, machineSlots.size());
        assertEquals(
            "input",
            machineSlots.get(0)
                .getAsJsonObject()
                .get("role")
                .getAsString());
        assertEquals(
            "c-ctrl",
            machineSlots.get(0)
                .getAsJsonObject()
                .get("owner")
                .getAsString());
        assertEquals(
            "output",
            machineSlots.get(1)
                .getAsJsonObject()
                .get("role")
                .getAsString());
        assertEquals(
            "gregtech:coke",
            machineSlots.get(1)
                .getAsJsonObject()
                .getAsJsonObject("item")
                .get("item")
                .getAsString());

        try {
            service.inspect(TestData.json("{\"handle\":\"c-unknown\"}"));
            fail("expected unknown handle");
        } catch (RpcException ex) {
            assertEquals(ErrorCodes.UNKNOWN_HANDLE, ex.code);
        }
        try {
            service.inspect(TestData.json("{\"handle\":\"c-gone\"}"));
            fail("expected not loaded");
        } catch (RpcException ex) {
            assertEquals(ErrorCodes.NOT_LOADED, ex.code);
        }
        assertRpcInvalid(() -> service.inspect((JsonObject) null));
        assertRpcInvalid(() -> service.inspect(TestData.json("{\"handle\":\"\"}")));
        assertEquals(
            "c-nbt",
            service.inspect(TestData.json("{\"handle\":\"c-nbt\"}"))
                .get("handle")
                .getAsString());
    }

    @Test
    public void inspectIncludesVirtualCircuitSlots() {
        FakeWorldGateway gw = new FakeWorldGateway();
        FakeContainer machine = new FakeContainer("m-furnace", "machine", "Electric Furnace", new Pos(0, 3, 64, 4))
            .machine(new MachineState(true, false, false, 0, 100, "", "idle", null));
        machine.addCircuit(new FakeCircuitSlot("c-furn", 4, "controller circuit", 6));
        gw.add(machine);
        ContainerApi service = new ContainerApi(gw, ItemLookup.empty());

        JsonObject inspected = service.inspect(TestData.json("{\"handle\":\"m-furnace\"}"));
        JsonArray circuits = inspected.getAsJsonArray("circuits");
        assertEquals(1, circuits.size());
        JsonObject circuit = circuits.get(0)
            .getAsJsonObject();
        assertEquals(
            "c-furn",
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
            6,
            circuit.get("circuit")
                .getAsInt());
        assertEquals(
            24,
            circuit.get("maxCircuit")
                .getAsInt());
    }
}
