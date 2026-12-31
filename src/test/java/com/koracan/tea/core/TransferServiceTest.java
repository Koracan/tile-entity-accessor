package com.koracan.tea.core;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import org.junit.Test;

import com.google.gson.JsonObject;
import com.koracan.tea.model.ContainerAccess;
import com.koracan.tea.model.ErrorCodes;
import com.koracan.tea.model.ItemLookup;
import com.koracan.tea.model.ItemStackData;
import com.koracan.tea.model.PartInfo;
import com.koracan.tea.model.Pos;
import com.koracan.tea.model.Roles;
import com.koracan.tea.model.SlotAccess;
import com.koracan.tea.model.TeaException;
import com.koracan.tea.rpc.RpcException;

public class TransferServiceTest {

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

    private static FakeContainer machine(String handle) {
        FakeContainer machine = new FakeContainer(handle, "multiblock", "Coke Oven", new Pos(0, 5, 64, 5));
        machine.parts.clear();
        machine.addPart(new PartInfo("c-ctrl", "Coke Oven", "controller"));
        machine.addPart(new PartInfo("c-hatch", "Coke Oven Hatch", "hatch"));
        return machine;
    }

    private static List<FakeSlot> allSlots(FakeContainer container) {
        List<FakeSlot> out = new ArrayList<FakeSlot>();
        for (SlotAccess slot : container.slots()) out.add((FakeSlot) slot);
        return out;
    }

    private static void assertStack(ItemStackData expected, ItemStackData actual) {
        assertNotNull("expected stack but was null", actual);
        assertTrue("expected " + expected + " but was " + actual, actual.sameItem(expected));
        assertEquals(expected.count, actual.count);
    }

    private static void assertRpcCode(int code, Runnable action) {
        try {
            action.run();
            fail("expected RpcException " + code);
        } catch (RpcException ex) {
            assertEquals(code, ex.code);
        }
    }

    private static void assertTeaCode(int code, Runnable action) {
        try {
            action.run();
            fail("expected TeaException " + code);
        } catch (TeaException ex) {
            assertEquals(code, ex.code);
        }
    }

    private static TransferResult runQuery(String query) {
        FakeWorldGateway gw = new FakeWorldGateway();
        FakeContainer src = TestData.chest("c-src", 0, 0, 64, 0, coal(10), charcoal(7), iron(5));
        FakeContainer dst = TestData
            .chest("c-dst", 0, 1, 64, 0, (ItemStackData) null, (ItemStackData) null, (ItemStackData) null);
        gw.add(src)
            .add(dst);
        return new TransferService(gw, ItemLookup.empty())
            .transfer(SlotSelector.all("c-src"), SlotSelector.all("c-dst"), query, 1000, false);
    }

    @Test
    public void movesMultipleStacksMergesPartiallyAndReportsCapacity() {
        FakeWorldGateway gw = new FakeWorldGateway();
        FakeContainer src = TestData.chest("c-src", 0, 0, 64, 0, coal(64), coal(20), iron(10));
        FakeContainer dst = TestData.chest("c-dst", 0, 1, 64, 0, coal(40), null);
        gw.add(src)
            .add(dst);
        FakeSlot src0 = (FakeSlot) src.slots()
            .get(0);
        FakeSlot src1 = (FakeSlot) src.slots()
            .get(1);
        FakeSlot src2 = (FakeSlot) src.slots()
            .get(2);
        FakeSlot dst0 = (FakeSlot) dst.slots()
            .get(0);
        FakeSlot dst1 = (FakeSlot) dst.slots()
            .get(1);

        TransferResult result = new TransferService(gw, ItemLookup.empty())
            .transfer(SlotSelector.all("c-src"), SlotSelector.all("c-dst"), "minecraft:coal", Integer.MAX_VALUE, false);

        assertEquals(84, result.moved);
        assertFalse(result.dryRun);
        assertEquals(4, result.toCapacityLeft);
        assertEquals(1, result.items.size());
        assertStack(TestData.stack("minecraft:coal", 84), result.items.get(0));
        assertNull(src0.stack);
        assertNull(src1.stack);
        assertStack(iron(10), src2.stack);
        assertStack(TestData.stack("minecraft:coal", 64), dst0.stack);
        assertStack(TestData.stack("minecraft:coal", 60), dst1.stack);
        assertEquals(1, src0.setCalls);
        assertEquals(1, src1.setCalls);
        assertEquals(0, src2.setCalls);
        assertEquals(1, dst0.setCalls);
        assertEquals(1, dst1.setCalls);

        JsonObject json = result.toJson(ItemLookup.empty());
        assertEquals(
            84,
            json.get("moved")
                .getAsInt());
        assertFalse(
            json.get("dryRun")
                .getAsBoolean());
        assertEquals(
            4,
            json.get("toCapacityLeft")
                .getAsInt());
        assertEquals(
            1,
            json.getAsJsonArray("items")
                .size());
        JsonObject item = json.getAsJsonArray("items")
            .get(0)
            .getAsJsonObject();
        assertEquals(
            "minecraft:coal",
            item.get("item")
                .getAsString());
        assertEquals(
            84,
            item.get("count")
                .getAsInt());
        assertFalse(item.has("meta"));
    }

    @Test
    public void itemFilterMatchesRegistryMetaAndDisplay() {
        TransferResult byRegistry = runQuery("minecraft:coal");
        assertEquals(17, byRegistry.moved);
        assertEquals(2, byRegistry.items.size());
        assertStack(TestData.stack("minecraft:coal", 10), byRegistry.items.get(0));
        assertStack(charcoal(7), byRegistry.items.get(1));

        TransferResult byMeta = runQuery("minecraft:coal@1");
        assertEquals(7, byMeta.moved);
        assertEquals(1, byMeta.items.size());
        assertStack(charcoal(7), byMeta.items.get(0));

        TransferResult byDisplay = runQuery("charcoal");
        assertEquals(7, byDisplay.moved);
        assertStack(charcoal(7), byDisplay.items.get(0));

        TransferResult byPartialDisplay = runQuery("iron");
        assertEquals(5, byPartialDisplay.moved);
        assertStack(iron(5), byPartialDisplay.items.get(0));

        TransferResult partialCloud = runQuery("coal");
        assertEquals(17, partialCloud.moved);

        TransferResult none = runQuery("minecraft:diamond");
        assertEquals(0, none.moved);
        assertTrue(none.items.isEmpty());
        assertEquals(0, runQuery("minecraft:diamond").items.size());
    }

    @Test
    public void countLimitSpreadsAcrossSourceSlots() {
        FakeWorldGateway gw = new FakeWorldGateway();
        FakeContainer src = TestData.chest("c-src", 0, 0, 64, 0, coal(10), coal(10), coal(10));
        FakeContainer dst = TestData.chest("c-dst", 0, 1, 64, 0, (ItemStackData) null);
        gw.add(src)
            .add(dst);
        TransferService service = new TransferService(gw, ItemLookup.empty());

        TransferResult result = service
            .transfer(SlotSelector.all("c-src"), SlotSelector.all("c-dst"), "minecraft:coal", 25, false);
        assertEquals(25, result.moved);
        assertEquals(39, result.toCapacityLeft);
        assertStack(TestData.stack("minecraft:coal", 25), result.items.get(0));
        assertNull(
            ((FakeSlot) src.slots()
                .get(0)).stack);
        assertNull(
            ((FakeSlot) src.slots()
                .get(1)).stack);
        assertStack(
            coal(5),
            ((FakeSlot) src.slots()
                .get(2)).stack);
        assertStack(
            TestData.stack("minecraft:coal", 25),
            ((FakeSlot) dst.slots()
                .get(0)).stack);

        FakeWorldGateway zeroGw = new FakeWorldGateway();
        FakeContainer zsrc = TestData.chest("c-zs", 0, 0, 64, 0, coal(10));
        FakeContainer zdst = TestData.chest("c-zd", 0, 1, 64, 0, (ItemStackData) null);
        zeroGw.add(zsrc)
            .add(zdst);
        TransferResult zero = new TransferService(zeroGw, ItemLookup.empty())
            .transfer(SlotSelector.all("c-zs"), SlotSelector.all("c-zd"), null, 0, false);
        assertEquals(0, zero.moved);
        assertTrue(zero.items.isEmpty());
        assertEquals(
            0,
            ((FakeSlot) zsrc.slots()
                .get(0)).setCalls);
        assertEquals(
            10,
            ((FakeSlot) zsrc.slots()
                .get(0)).stack.count);

        TransferResult negative = new TransferService(zeroGw, ItemLookup.empty())
            .transfer(SlotSelector.all("c-zs"), SlotSelector.all("c-zd"), null, -3, false);
        assertEquals(0, negative.moved);
    }

    @Test
    public void capacityLimitsAndNonInsertableTargets() {
        FakeWorldGateway gw = new FakeWorldGateway();
        FakeContainer src = TestData.chest("c-src", 0, 0, 64, 0, coal(30));
        FakeContainer dst = TestData.chest("c-dst", 0, 1, 64, 0, coal(10), (ItemStackData) null, (ItemStackData) null);
        ((FakeSlot) dst.slots()
            .get(0)).capacity(16);
        ((FakeSlot) dst.slots()
            .get(1)).capacity(16);
        ((FakeSlot) dst.slots()
            .get(2)).capacity(16)
                .insertable(false);
        gw.add(src)
            .add(dst);

        TransferResult result = new TransferService(gw, ItemLookup.empty())
            .transfer(SlotSelector.all("c-src"), SlotSelector.all("c-dst"), "minecraft:coal", Integer.MAX_VALUE, false);
        assertEquals(22, result.moved);
        assertEquals(0, result.toCapacityLeft);
        assertStack(TestData.stack("minecraft:coal", 22), result.items.get(0));
        assertStack(
            coal(8),
            ((FakeSlot) src.slots()
                .get(0)).stack);
        assertStack(
            coal(16),
            ((FakeSlot) dst.slots()
                .get(0)).stack);
        assertStack(
            coal(16),
            ((FakeSlot) dst.slots()
                .get(1)).stack);
        assertNull(
            ((FakeSlot) dst.slots()
                .get(2)).stack);
        assertEquals(
            0,
            ((FakeSlot) dst.slots()
                .get(2)).setCalls);
    }

    @Test
    public void respectsCanExtractAndCanInsert() {
        FakeWorldGateway gw = new FakeWorldGateway();
        FakeContainer src = TestData.chest("c-src", 0, 0, 64, 0, coal(10), coal(5));
        FakeContainer dst = TestData.chest("c-dst", 0, 1, 64, 0, (ItemStackData) null, (ItemStackData) null);
        ((FakeSlot) src.slots()
            .get(0)).extractable(false);
        ((FakeSlot) dst.slots()
            .get(0)).insertable(false);
        gw.add(src)
            .add(dst);

        TransferResult result = new TransferService(gw, ItemLookup.empty())
            .transfer(SlotSelector.all("c-src"), SlotSelector.all("c-dst"), "minecraft:coal", Integer.MAX_VALUE, false);
        assertEquals(5, result.moved);
        assertEquals(59, result.toCapacityLeft);
        assertStack(
            coal(10),
            ((FakeSlot) src.slots()
                .get(0)).stack);
        assertNull(
            ((FakeSlot) src.slots()
                .get(1)).stack);
        assertNull(
            ((FakeSlot) dst.slots()
                .get(0)).stack);
        assertStack(
            coal(5),
            ((FakeSlot) dst.slots()
                .get(1)).stack);
    }

    @Test
    public void dryRunSimulatesWithoutWriting() {
        FakeWorldGateway gw = new FakeWorldGateway();
        FakeContainer src = TestData.chest("c-src", 0, 0, 64, 0, coal(64), coal(20));
        FakeContainer dst = TestData.chest("c-dst", 0, 1, 64, 0, coal(40), (ItemStackData) null);
        gw.add(src)
            .add(dst);

        TransferResult result = new TransferService(gw, ItemLookup.empty())
            .transfer(SlotSelector.all("c-src"), SlotSelector.all("c-dst"), "minecraft:coal", Integer.MAX_VALUE, true);
        assertEquals(84, result.moved);
        assertTrue(result.dryRun);
        assertEquals(4, result.toCapacityLeft);
        assertEquals(1, result.items.size());
        assertStack(TestData.stack("minecraft:coal", 84), result.items.get(0));
        assertTrue(
            result.toJson(ItemLookup.empty())
                .get("dryRun")
                .getAsBoolean());
        for (FakeSlot slot : allSlots(src)) assertEquals(0, slot.setCalls);
        for (FakeSlot slot : allSlots(dst)) assertEquals(0, slot.setCalls);
        assertStack(
            coal(64),
            ((FakeSlot) src.slots()
                .get(0)).stack);
        assertStack(
            coal(20),
            ((FakeSlot) src.slots()
                .get(1)).stack);
        assertStack(
            coal(40),
            ((FakeSlot) dst.slots()
                .get(0)).stack);
        assertNull(
            ((FakeSlot) dst.slots()
                .get(1)).stack);
    }

    @Test
    public void rollsBackWritesWhenSetThrows() {
        FakeWorldGateway gw = new FakeWorldGateway();
        FakeContainer src = TestData.chest("c-src", 0, 0, 64, 0, coal(64), iron(64));
        FakeContainer dst = TestData.chest("c-dst", 0, 1, 64, 0, (ItemStackData) null, (ItemStackData) null);
        ((FakeSlot) dst.slots()
            .get(1)).failOnceOnSet(new RuntimeException("boom"), true);
        gw.add(src)
            .add(dst);

        try {
            new TransferService(gw, ItemLookup.empty())
                .transfer(SlotSelector.all("c-src"), SlotSelector.all("c-dst"), null, Integer.MAX_VALUE, false);
            fail("expected failure");
        } catch (TeaException ex) {
            assertEquals(ErrorCodes.INTERNAL, ex.code);
            assertTrue(
                ex.getMessage(),
                ex.getMessage()
                    .contains("boom"));
            assertTrue(
                ex.getMessage(),
                ex.getMessage()
                    .contains("(rolled back)"));
        }
        assertStack(
            coal(64),
            ((FakeSlot) src.slots()
                .get(0)).stack);
        assertStack(
            iron(64),
            ((FakeSlot) src.slots()
                .get(1)).stack);
        assertNull(
            ((FakeSlot) dst.slots()
                .get(0)).stack);
        assertNull(
            ((FakeSlot) dst.slots()
                .get(1)).stack);
    }

    @Test
    public void preservesTeaExceptionCodeOnFailure() {
        FakeWorldGateway gw = new FakeWorldGateway();
        FakeContainer src = TestData.chest("c-src", 0, 0, 64, 0, coal(64));
        FakeContainer dst = TestData.chest("c-dst", 0, 1, 64, 0, (ItemStackData) null);
        ((FakeSlot) dst.slots()
            .get(0)).failOnceOnSet(new TeaException(ErrorCodes.BAD_STATE, "slot locked"), true);
        gw.add(src)
            .add(dst);

        try {
            new TransferService(gw, ItemLookup.empty())
                .transfer(SlotSelector.all("c-src"), SlotSelector.all("c-dst"), null, Integer.MAX_VALUE, false);
            fail("expected failure");
        } catch (TeaException ex) {
            assertEquals(ErrorCodes.BAD_STATE, ex.code);
            assertTrue(
                ex.getMessage(),
                ex.getMessage()
                    .startsWith("slot locked"));
        }
        assertStack(
            coal(64),
            ((FakeSlot) src.slots()
                .get(0)).stack);
        assertNull(
            ((FakeSlot) dst.slots()
                .get(0)).stack);
    }

    @Test
    public void reportsIncompleteRollbackWhenRestoreFails() {
        FakeWorldGateway gw = new FakeWorldGateway();
        FakeContainer src = TestData.chest("c-src", 0, 0, 64, 0, coal(64), iron(64));
        FakeContainer dst = TestData.chest("c-dst", 0, 1, 64, 0, (ItemStackData) null, (ItemStackData) null);
        ((FakeSlot) dst.slots()
            .get(1)).failOnSet(new RuntimeException("stuck"));
        gw.add(src)
            .add(dst);

        try {
            new TransferService(gw, ItemLookup.empty())
                .transfer(SlotSelector.all("c-src"), SlotSelector.all("c-dst"), null, Integer.MAX_VALUE, false);
            fail("expected failure");
        } catch (TeaException ex) {
            assertEquals(ErrorCodes.INTERNAL, ex.code);
            assertTrue(
                ex.getMessage(),
                ex.getMessage()
                    .contains("rollback incomplete"));
        }
        assertStack(
            coal(64),
            ((FakeSlot) src.slots()
                .get(0)).stack);
        assertStack(
            iron(64),
            ((FakeSlot) src.slots()
                .get(1)).stack);
        assertNull(
            ((FakeSlot) dst.slots()
                .get(0)).stack);
        assertNull(
            ((FakeSlot) dst.slots()
                .get(1)).stack);
    }

    @Test
    public void sameContainerConsolidatesWithoutDuplication() {
        FakeWorldGateway gw = new FakeWorldGateway();
        FakeContainer chest = TestData.chest("c-one", 0, 0, 64, 0, coal(10), coal(30), coal(5));
        gw.add(chest);
        TransferResult result = new TransferService(gw, ItemLookup.empty())
            .transfer(SlotSelector.all("c-one"), SlotSelector.all("c-one"), null, Integer.MAX_VALUE, false);
        assertEquals(35, result.moved);
        assertStack(TestData.stack("minecraft:coal", 35), result.items.get(0));
        assertStack(
            coal(45),
            ((FakeSlot) chest.slots()
                .get(0)).stack);
        assertNull(
            ((FakeSlot) chest.slots()
                .get(1)).stack);
        assertNull(
            ((FakeSlot) chest.slots()
                .get(2)).stack);
        assertEquals(1, gw.openCalls);
    }

    @Test
    public void sameContainerConsolidationWithFreshSlotWrappers() {
        FakeWorldGateway gw = new FakeWorldGateway();
        FakeContainer chest = TestData.chest("c-one", 0, 0, 64, 0, coal(10), coal(30), coal(5))
            .freshSlotWrappers();
        gw.add(chest);
        TransferResult result = new TransferService(gw, ItemLookup.empty())
            .transfer(SlotSelector.all("c-one"), SlotSelector.all("c-one"), null, Integer.MAX_VALUE, false);
        assertEquals(35, result.moved);
        assertEquals(1, gw.openCalls);
        int total = 0;
        for (SlotAccess slot : chest.slots) {
            ItemStackData stack = slot.get();
            total += stack == null ? 0 : stack.count;
        }
        assertEquals(45, total);
        assertStack(coal(45), ((FakeSlot) chest.slots.get(0)).stack);
        assertNull(((FakeSlot) chest.slots.get(1)).stack);
        assertNull(((FakeSlot) chest.slots.get(2)).stack);
    }

    @Test
    public void sameContainerSlotSelectors() {
        FakeWorldGateway gw = new FakeWorldGateway();
        FakeContainer chest = TestData.chest("c-one", 0, 0, 64, 0, coal(50), coal(50));
        gw.add(chest);
        TransferResult moved = new TransferService(gw, ItemLookup.empty())
            .transfer(SlotSelector.bySlot("c-one", 0), SlotSelector.bySlot("c-one", 1), null, Integer.MAX_VALUE, false);
        assertEquals(14, moved.moved);
        assertStack(
            coal(36),
            ((FakeSlot) chest.slots()
                .get(0)).stack);
        assertStack(
            coal(64),
            ((FakeSlot) chest.slots()
                .get(1)).stack);

        FakeWorldGateway selfGw = new FakeWorldGateway();
        FakeContainer self = TestData.chest("c-self", 0, 0, 64, 0, coal(10));
        selfGw.add(self);
        TransferResult selfResult = new TransferService(selfGw, ItemLookup.empty()).transfer(
            SlotSelector.bySlot("c-self", 0),
            SlotSelector.bySlot("c-self", 0),
            null,
            Integer.MAX_VALUE,
            false);
        assertEquals(0, selfResult.moved);
        assertEquals(
            0,
            ((FakeSlot) self.slots()
                .get(0)).setCalls);

        FakeWorldGateway toSlotGw = new FakeWorldGateway();
        FakeContainer toSlot = TestData.chest("c-ts", 0, 0, 64, 0, coal(10), coal(30));
        toSlotGw.add(toSlot);
        TransferResult toSlotResult = new TransferService(toSlotGw, ItemLookup.empty())
            .transfer(SlotSelector.all("c-ts"), SlotSelector.bySlot("c-ts", 0), null, Integer.MAX_VALUE, false);
        assertEquals(30, toSlotResult.moved);
        assertStack(
            coal(40),
            ((FakeSlot) toSlot.slots()
                .get(0)).stack);
        assertNull(
            ((FakeSlot) toSlot.slots()
                .get(1)).stack);

        FakeWorldGateway fromSlotGw = new FakeWorldGateway();
        FakeContainer fromSlot = TestData.chest("c-fs", 0, 0, 64, 0, coal(10), coal(30));
        fromSlotGw.add(fromSlot);
        TransferResult fromSlotResult = new TransferService(fromSlotGw, ItemLookup.empty())
            .transfer(SlotSelector.bySlot("c-fs", 0), SlotSelector.all("c-fs"), null, Integer.MAX_VALUE, false);
        assertEquals(0, fromSlotResult.moved);
        assertEquals(
            0,
            ((FakeSlot) fromSlot.slots()
                .get(0)).setCalls);
        assertEquals(
            0,
            ((FakeSlot) fromSlot.slots()
                .get(1)).setCalls);
    }

    @Test
    public void sameContainerDifferentItemsDoNotChurn() {
        FakeWorldGateway gw = new FakeWorldGateway();
        FakeContainer chest = TestData.chest("c-one", 0, 0, 64, 0, coal(10), iron(10));
        gw.add(chest);
        TransferResult result = new TransferService(gw, ItemLookup.empty())
            .transfer(SlotSelector.all("c-one"), SlotSelector.all("c-one"), null, Integer.MAX_VALUE, false);
        assertEquals(0, result.moved);
        assertTrue(result.items.isEmpty());
        assertEquals(
            0,
            ((FakeSlot) chest.slots()
                .get(0)).setCalls);
        assertEquals(
            0,
            ((FakeSlot) chest.slots()
                .get(1)).setCalls);
    }

    @Test
    public void machineRolesAndRequirements() {
        FakeWorldGateway gw = new FakeWorldGateway();
        FakeContainer machine = machine("m-oven");
        FakeSlot input = machine.addSlot("c-ctrl", 0, Roles.INPUT, coal(10));
        FakeSlot outputCtrl = machine.addSlot("c-ctrl", 1, Roles.OUTPUT, coke(5));
        FakeSlot outputHatch = machine.addSlot("c-hatch", 0, Roles.OUTPUT, coke(3));
        FakeContainer chest = TestData
            .chest("c-chest", 0, 0, 64, 0, (ItemStackData) null, (ItemStackData) null, (ItemStackData) null);
        gw.add(machine)
            .add(chest);
        TransferService service = new TransferService(gw, ItemLookup.empty());

        assertRpcCode(
            -32602,
            () -> service
                .transfer(SlotSelector.all("m-oven"), SlotSelector.all("c-chest"), null, Integer.MAX_VALUE, false));
        assertRpcCode(
            -32602,
            () -> service.transfer(
                SlotSelector.byRole("m-oven", Roles.ALL),
                SlotSelector.all("c-chest"),
                null,
                Integer.MAX_VALUE,
                false));
        assertRpcCode(
            -32602,
            () -> service.transfer(
                SlotSelector.byRole("m-oven", Roles.OTHER),
                SlotSelector.all("c-chest"),
                null,
                Integer.MAX_VALUE,
                false));
        assertRpcCode(
            -32602,
            () -> service.transfer(
                new SlotSelector("m-oven", 0, Roles.INPUT),
                SlotSelector.all("c-chest"),
                null,
                Integer.MAX_VALUE,
                false));

        gw.openCalls = 0;
        TransferResult outputs = service.transfer(
            SlotSelector.byRole("m-oven", Roles.OUTPUT),
            SlotSelector.all("c-chest"),
            null,
            Integer.MAX_VALUE,
            false);
        assertEquals(8, outputs.moved);
        assertEquals(1, outputs.items.size());
        assertStack(TestData.stack("gregtech:coke", 8), outputs.items.get(0));
        assertNull(outputCtrl.stack);
        assertNull(outputHatch.stack);
        assertStack(coal(10), input.stack);
        assertStack(
            TestData.stack("gregtech:coke", 8),
            ((FakeSlot) chest.slots()
                .get(0)).stack);
        assertEquals(2, gw.openCalls);
    }

    @Test
    public void machineStorageRoleSelectsStorageSlots() {
        FakeWorldGateway gw = new FakeWorldGateway();
        FakeContainer machine = machine("m-buffer");
        FakeSlot input = machine.addSlot("c-ctrl", 0, Roles.INPUT, coal(5));
        FakeSlot storage = machine.addSlot("c-ctrl", 1, Roles.STORAGE, coal(10));
        FakeSlot other = machine.addSlot("c-ctrl", 2, Roles.OTHER, coke(3));
        FakeContainer chest = TestData.chest("c-chest", 0, 0, 64, 0, coal(7), (ItemStackData) null);
        gw.add(machine)
            .add(chest);
        TransferService service = new TransferService(gw, ItemLookup.empty());

        TransferResult extracted = service.transfer(
            SlotSelector.byRole("m-buffer", Roles.STORAGE),
            SlotSelector.all("c-chest"),
            "minecraft:coal",
            Integer.MAX_VALUE,
            false);
        assertEquals(10, extracted.moved);
        assertNull(storage.stack);
        assertStack(coal(5), input.stack);
        assertStack(coke(3), other.stack);
        assertStack(
            coal(17),
            ((FakeSlot) chest.slots()
                .get(0)).stack);

        TransferResult inserted = service.transfer(
            SlotSelector.all("c-chest"),
            SlotSelector.byRole("m-buffer", Roles.STORAGE),
            "minecraft:coal",
            4,
            false);
        assertEquals(4, inserted.moved);
        assertStack(coal(4), storage.stack);
        assertStack(
            coal(13),
            ((FakeSlot) chest.slots()
                .get(0)).stack);
        assertStack(coal(5), input.stack);
        assertStack(coke(3), other.stack);
    }

    @Test
    public void machinePartSlotSelection() {
        FakeWorldGateway gw = new FakeWorldGateway();
        FakeContainer machine = machine("m-oven");
        FakeSlot input = machine.addSlot("c-ctrl", 0, Roles.INPUT, coal(10));
        FakeSlot output = machine.addSlot("c-hatch", 0, Roles.OUTPUT, coke(4));
        FakeSlot storageCtrl = machine.addSlot("c-ctrl", 1, Roles.STORAGE, iron(3));
        FakeSlot storageHatch = machine.addSlot("c-hatch", 1, Roles.STORAGE, iron(2));
        FakeContainer chest = TestData.chest("c-chest", 0, 0, 64, 0, coal(7), (ItemStackData) null);
        gw.add(machine)
            .add(chest);
        TransferService service = new TransferService(gw, ItemLookup.empty());

        TransferResult fromPart = service.transfer(
            SlotSelector.byOwnerSlot("m-oven", "c-hatch", 0),
            SlotSelector.all("c-chest"),
            null,
            Integer.MAX_VALUE,
            false);
        assertEquals(4, fromPart.moved);
        assertNull(output.stack);
        assertStack(coal(10), input.stack);
        assertStack(
            coke(4),
            ((FakeSlot) chest.slots()
                .get(1)).stack);

        TransferResult intoPart = service.transfer(
            SlotSelector.all("c-chest"),
            SlotSelector.byOwnerSlot("m-oven", "c-ctrl", 0),
            "minecraft:coal",
            Integer.MAX_VALUE,
            false);
        assertEquals(7, intoPart.moved);
        assertStack(coal(17), input.stack);
        assertNull(output.stack);

        TransferResult scopedRole = service.transfer(
            new SlotSelector("m-oven", null, Roles.STORAGE, "c-hatch"),
            SlotSelector.all("c-chest"),
            null,
            Integer.MAX_VALUE,
            false);
        assertEquals(2, scopedRole.moved);
        assertNull(storageHatch.stack);
        assertStack(iron(3), storageCtrl.stack);

        assertRpcCode(
            -32602,
            () -> service.transfer(
                SlotSelector.byOwnerSlot("m-oven", "c-nope", 0),
                SlotSelector.all("c-chest"),
                null,
                Integer.MAX_VALUE,
                false));
        assertRpcCode(
            -32602,
            () -> service.transfer(
                SlotSelector.byOwnerSlot("m-oven", "c-ctrl", 9),
                SlotSelector.all("c-chest"),
                null,
                Integer.MAX_VALUE,
                false));
    }

    @Test
    public void machineInputSourceAndTarget() {
        FakeWorldGateway gw = new FakeWorldGateway();
        FakeContainer machine = machine("m-oven");
        FakeSlot input0 = machine.addSlot("c-ctrl", 0, Roles.INPUT, coal(10));
        FakeSlot input1 = machine.addSlot("c-ctrl", 2, Roles.INPUT, coal(30));
        FakeSlot output = machine.addSlot("c-ctrl", 1, Roles.OUTPUT, coke(4));
        FakeContainer chest = TestData.chest("c-chest", 0, 0, 64, 0, coal(7), (ItemStackData) null);
        gw.add(machine)
            .add(chest);
        TransferService service = new TransferService(gw, ItemLookup.empty());

        TransferResult out = service.transfer(
            SlotSelector.byRole("m-oven", Roles.OUTPUT),
            SlotSelector.all("c-chest"),
            null,
            Integer.MAX_VALUE,
            false);
        assertEquals(4, out.moved);
        assertNull(output.stack);
        assertStack(
            coke(4),
            ((FakeSlot) chest.slots()
                .get(1)).stack);

        TransferResult in = service.transfer(
            SlotSelector.all("c-chest"),
            SlotSelector.byRole("m-oven", Roles.INPUT),
            "minecraft:coal",
            Integer.MAX_VALUE,
            false);
        assertEquals(7, in.moved);
        assertEquals(81, in.toCapacityLeft);
        assertStack(coal(17), input0.stack);
        assertStack(coal(30), input1.stack);
        assertEquals(Roles.OUTPUT, output.role());
        assertNull(output.stack);

        TransferResult consolidate = service.transfer(
            SlotSelector.byRole("m-oven", Roles.INPUT),
            SlotSelector.byRole("m-oven", Roles.INPUT),
            "minecraft:coal",
            Integer.MAX_VALUE,
            false);
        assertEquals(30, consolidate.moved);
        assertStack(coal(47), input0.stack);
        assertNull(input1.stack);
    }

    @Test
    public void plainContainerSelectors() {
        FakeWorldGateway gw = new FakeWorldGateway();
        FakeContainer src = new FakeContainer("c-src", "chest", "Chest", new Pos(0, 0, 64, 0));
        FakeSlot slot0 = src.addSlot("c-src", 0, Roles.STORAGE, coal(10));
        FakeSlot slot1 = src.addSlot("c-src", 1, Roles.INPUT, iron(5));
        FakeSlot slot2 = src.addSlot("c-src", 2, Roles.STORAGE, coal(20));
        FakeContainer dst = TestData
            .chest("c-dst", 0, 1, 64, 0, (ItemStackData) null, (ItemStackData) null, (ItemStackData) null);
        gw.add(src)
            .add(dst);
        TransferService service = new TransferService(gw, ItemLookup.empty());

        assertRpcCode(
            -32602,
            () -> service
                .transfer(SlotSelector.bySlot("c-src", 9), SlotSelector.all("c-dst"), null, Integer.MAX_VALUE, false));
        assertRpcCode(
            -32602,
            () -> service.transfer(
                new SlotSelector("c-src", -1, null),
                SlotSelector.all("c-dst"),
                null,
                Integer.MAX_VALUE,
                false));
        assertRpcCode(
            -32602,
            () -> service.transfer(
                SlotSelector.byRole("c-src", "foo"),
                SlotSelector.all("c-dst"),
                null,
                Integer.MAX_VALUE,
                false));

        TransferResult other = service.transfer(
            SlotSelector.byRole("c-src", Roles.OTHER),
            SlotSelector.all("c-dst"),
            null,
            Integer.MAX_VALUE,
            false);
        assertEquals(0, other.moved);
        assertEquals(192, other.toCapacityLeft);
        assertTrue(other.items.isEmpty());

        TransferResult explicit = service.transfer(
            new SlotSelector("c-src", 0, Roles.INPUT),
            SlotSelector.all("c-dst"),
            null,
            Integer.MAX_VALUE,
            false);
        assertEquals(10, explicit.moved);
        assertNull(slot0.stack);
        assertStack(iron(5), slot1.stack);
        assertStack(coal(20), slot2.stack);
    }

    @Test
    public void plainContainerRoleFiltering() {
        FakeWorldGateway gw = new FakeWorldGateway();
        FakeContainer src = new FakeContainer("c-src", "chest", "Chest", new Pos(0, 0, 64, 0));
        src.addSlot("c-src", 0, Roles.STORAGE, coal(10));
        src.addSlot("c-src", 1, Roles.INPUT, iron(5));
        src.addSlot("c-src", 2, Roles.STORAGE, coal(20));
        FakeContainer dst = TestData
            .chest("c-dst", 0, 1, 64, 0, (ItemStackData) null, (ItemStackData) null, (ItemStackData) null);
        gw.add(src)
            .add(dst);
        TransferService service = new TransferService(gw, ItemLookup.empty());

        TransferResult storage = service.transfer(
            SlotSelector.byRole("c-src", Roles.STORAGE),
            SlotSelector.all("c-dst"),
            null,
            Integer.MAX_VALUE,
            false);
        assertEquals(30, storage.moved);
        assertEquals(1, storage.items.size());
        assertStack(TestData.stack("minecraft:coal", 30), storage.items.get(0));
    }

    @Test
    public void unknownNotLoadedAndSingleOpenForSameHandle() {
        FakeWorldGateway gw = new FakeWorldGateway();
        FakeContainer chest = TestData.chest("c-one", 0, 0, 64, 0, coal(10), coal(30));
        gw.add(chest);
        gw.markNotLoaded("c-unloaded");
        TransferService service = new TransferService(gw, ItemLookup.empty());

        assertTeaCode(
            ErrorCodes.UNKNOWN_HANDLE,
            () -> service.transfer(SlotSelector.all("c-nope"), SlotSelector.all("c-one"), null, 100, false));
        assertTeaCode(
            ErrorCodes.UNKNOWN_HANDLE,
            () -> service.transfer(SlotSelector.all("c-one"), SlotSelector.all("c-nope"), null, 100, false));
        assertTeaCode(
            ErrorCodes.NOT_LOADED,
            () -> service.transfer(SlotSelector.all("c-unloaded"), SlotSelector.all("c-one"), null, 100, false));
        assertTeaCode(
            ErrorCodes.NOT_LOADED,
            () -> service.transfer(SlotSelector.all("c-one"), SlotSelector.all("c-unloaded"), null, 100, false));

        gw.openCalls = 0;
        TransferResult result = service
            .transfer(SlotSelector.all("c-one"), SlotSelector.all("c-one"), null, 100, false);
        assertEquals(30, result.moved);
        assertEquals(1, gw.openCalls);
    }

    @Test
    public void zeroMatchesIsNormalResult() {
        FakeWorldGateway gw = new FakeWorldGateway();
        FakeContainer src = TestData.chest("c-src", 0, 0, 64, 0, coal(10));
        FakeContainer dst = TestData.chest("c-dst", 0, 1, 64, 0, (ItemStackData) null);
        gw.add(src)
            .add(dst);

        TransferResult result = new TransferService(gw, ItemLookup.empty()).transfer(
            SlotSelector.all("c-src"),
            SlotSelector.all("c-dst"),
            "minecraft:diamond",
            Integer.MAX_VALUE,
            false);
        assertEquals(0, result.moved);
        assertFalse(result.dryRun);
        assertTrue(result.items.isEmpty());
        assertEquals(64, result.toCapacityLeft);
        assertEquals(
            0,
            ((FakeSlot) src.slots()
                .get(0)).setCalls);
        assertEquals(
            0,
            ((FakeSlot) dst.slots()
                .get(0)).setCalls);
        assertEquals(
            10,
            ((FakeSlot) src.slots()
                .get(0)).stack.count);
    }

    @Test
    public void withdrawPrototypeRespectsPriorityAndIsAllOrNothing() {
        FakeContainer first = TestData.chest("c-first", 0, 0, 64, 0, coal(10), coal(5));
        FakeContainer second = TestData.chest("c-second", 0, 1, 64, 0, coal(20));
        List<ContainerAccess> containers = Arrays.<ContainerAccess>asList(first, second);

        List<ItemStackData> withdrawn = TransferService.withdrawPrototype(coal(1), 12, containers);
        assertEquals(1, withdrawn.size());
        assertStack(TestData.stack("minecraft:coal", 12), withdrawn.get(0));
        assertNull(
            ((FakeSlot) first.slots()
                .get(0)).stack);
        assertStack(
            coal(3),
            ((FakeSlot) first.slots()
                .get(1)).stack);
        assertStack(
            coal(20),
            ((FakeSlot) second.slots()
                .get(0)).stack);

        FakeContainer a = TestData.chest("c-a", 0, 0, 64, 0, coal(10), coal(5));
        FakeContainer b = TestData.chest("c-b", 0, 1, 64, 0, coal(20));
        List<ContainerAccess> fresh = Arrays.<ContainerAccess>asList(a, b);
        try {
            TransferService.withdrawPrototype(coal(1), 50, fresh);
            fail("expected insufficient");
        } catch (TeaException ex) {
            assertEquals(ErrorCodes.BAD_STATE, ex.code);
            assertTrue(
                ex.getMessage()
                    .contains("insufficient"));
        }
        assertEquals(
            0,
            ((FakeSlot) a.slots()
                .get(0)).setCalls);
        assertEquals(
            10,
            ((FakeSlot) a.slots()
                .get(0)).stack.count);
        assertEquals(
            20,
            ((FakeSlot) b.slots()
                .get(0)).stack.count);

        FakeContainer locked = TestData.chest("c-locked", 0, 0, 64, 0, coal(10), coal(5));
        ((FakeSlot) locked.slots()
            .get(0)).extractable(false);
        FakeContainer open = TestData.chest("c-open", 0, 1, 64, 0, coal(20));
        List<ItemStackData> partial = TransferService
            .withdrawPrototype(coal(1), 12, Arrays.<ContainerAccess>asList(locked, open));
        assertStack(TestData.stack("minecraft:coal", 12), partial.get(0));
        assertStack(
            coal(10),
            ((FakeSlot) locked.slots()
                .get(0)).stack);
        assertNull(
            ((FakeSlot) locked.slots()
                .get(1)).stack);
        assertStack(
            coal(13),
            ((FakeSlot) open.slots()
                .get(0)).stack);
    }

    @Test
    public void withdrawPrototypeMatchesMetaAndNbtDigest() {
        FakeContainer container = TestData.chest(
            "c-nbt",
            0,
            0,
            64,
            0,
            charcoal(10),
            TestData.nbtStack("minecraft:coal", 5, "Special Coal", "digest-a"),
            coal(10));
        List<ContainerAccess> list = Arrays.<ContainerAccess>asList(container);

        List<ItemStackData> plain = TransferService.withdrawPrototype(coal(1), 4, list);
        assertStack(TestData.stack("minecraft:coal", 4), plain.get(0));
        assertStack(
            charcoal(10),
            ((FakeSlot) container.slots()
                .get(0)).stack);
        assertStack(
            coal(6),
            ((FakeSlot) container.slots()
                .get(2)).stack);

        List<ItemStackData> special = TransferService
            .withdrawPrototype(TestData.nbtStack("minecraft:coal", 1, "Special Coal", "digest-a"), 5, list);
        assertStack(TestData.nbtStack("minecraft:coal", 5, "Special Coal", "digest-a"), special.get(0));
        assertNull(
            ((FakeSlot) container.slots()
                .get(1)).stack);
        assertStack(
            coal(6),
            ((FakeSlot) container.slots()
                .get(2)).stack);
        assertStack(
            charcoal(10),
            ((FakeSlot) container.slots()
                .get(0)).stack);
    }

    @Test
    public void withdrawPrototypeFromSlotsRollsBackOnFailure() {
        FakeSlot slot0 = new FakeSlot("c-x", 0, Roles.STORAGE, coal(10)).capacity(64);
        FakeSlot slot1 = new FakeSlot("c-x", 1, Roles.STORAGE, coal(10)).capacity(64)
            .failOnceOnSet(new RuntimeException("boom"), true);
        try {
            TransferService.withdrawPrototypeFromSlots(coal(1), 15, Arrays.<SlotAccess>asList(slot0, slot1));
            fail("expected failure");
        } catch (TeaException ex) {
            assertEquals(ErrorCodes.INTERNAL, ex.code);
            assertTrue(
                ex.getMessage()
                    .contains("boom"));
        }
        assertStack(coal(10), slot0.stack);
        assertStack(coal(10), slot1.stack);
    }

    @Test
    public void insertIntoContainerPartialAndAtomic() {
        FakeContainer target = TestData
            .chest("c-dst", 0, 0, 64, 0, coal(30), iron(10), (ItemStackData) null, (ItemStackData) null);
        FakeSlot s0 = (FakeSlot) target.slots()
            .get(0);
        FakeSlot s1 = (FakeSlot) target.slots()
            .get(1);
        FakeSlot s2 = (FakeSlot) target.slots()
            .get(2);
        FakeSlot s3 = (FakeSlot) target.slots()
            .get(3);
        s0.capacity(64);
        s1.capacity(64);
        s2.capacity(16);
        s3.insertable(false);

        int inserted = TransferService.insertIntoContainer(target, coal(50), false);
        assertEquals(50, inserted);
        assertStack(coal(64), s0.stack);
        assertStack(iron(10), s1.stack);
        assertStack(coal(16), s2.stack);
        assertNull(s3.stack);
        assertEquals(1, s0.setCalls);
        assertEquals(0, s1.setCalls);
        assertEquals(1, s2.setCalls);
        assertEquals(0, s3.setCalls);

        FakeContainer partialTarget = TestData.chest("c-p", 0, 0, 64, 0, coal(30), (ItemStackData) null);
        ((FakeSlot) partialTarget.slots()
            .get(0)).capacity(64);
        ((FakeSlot) partialTarget.slots()
            .get(1)).capacity(16);
        assertEquals(50, TransferService.insertIntoContainer(partialTarget, coal(100), false));
        assertStack(
            coal(64),
            ((FakeSlot) partialTarget.slots()
                .get(0)).stack);
        assertStack(
            coal(16),
            ((FakeSlot) partialTarget.slots()
                .get(1)).stack);

        FakeContainer dryTarget = TestData.chest("c-dry", 0, 0, 64, 0, (ItemStackData) null);
        assertEquals(50, TransferService.insertIntoContainer(dryTarget, coal(50), true));
        assertEquals(
            0,
            ((FakeSlot) dryTarget.slots()
                .get(0)).setCalls);
        assertNull(
            ((FakeSlot) dryTarget.slots()
                .get(0)).stack);

        FakeContainer full = TestData.chest("c-full", 0, 0, 64, 0, iron(64), (ItemStackData) null);
        ((FakeSlot) full.slots()
            .get(1)).insertable(false);
        assertEquals(0, TransferService.insertIntoContainer(full, coal(5), false));
        assertEquals(
            0,
            ((FakeSlot) full.slots()
                .get(0)).setCalls);
        assertEquals(0, TransferService.insertIntoContainer(full, null, false));
        assertEquals(0, TransferService.insertIntoContainer(full, coal(0), false));
    }

    @Test
    public void insertIntoSlotsRollsBackOnFailure() {
        FakeSlot slot0 = new FakeSlot("c-y", 0, Roles.STORAGE, null).capacity(4);
        FakeSlot slot1 = new FakeSlot("c-y", 1, Roles.STORAGE, null).capacity(64)
            .failOnceOnSet(new RuntimeException("boom"), true);
        try {
            TransferService.insertIntoSlots(Arrays.<SlotAccess>asList(slot0, slot1), coal(10), false);
            fail("expected failure");
        } catch (TeaException ex) {
            assertEquals(ErrorCodes.INTERNAL, ex.code);
        }
        assertNull(slot0.stack);
        assertNull(slot1.stack);
    }

    @Test
    public void moveSlotsStaticCoreHonoursFilter() {
        FakeSlot source = new FakeSlot("c-a", 0, Roles.STORAGE, coal(10));
        FakeSlot target = new FakeSlot("c-b", 0, Roles.STORAGE, null);
        TransferResult result = TransferService.moveSlots(
            Arrays.<SlotAccess>asList(source),
            Arrays.<SlotAccess>asList(target),
            stack -> "minecraft:coal".equals(stack.item),
            4,
            false);
        assertEquals(4, result.moved);
        assertEquals(6, source.stack.count);
        assertEquals(4, target.stack.count);
        assertEquals(60, result.toCapacityLeft);
    }

    @Test
    public void allToLaterSlotMovesWithoutDuplication() {
        FakeWorldGateway gw = new FakeWorldGateway();
        FakeContainer chest = TestData.chest("c-one", 0, 0, 64, 0, coal(20), coal(10));
        gw.add(chest);
        TransferResult result = new TransferService(gw, ItemLookup.empty())
            .transfer(SlotSelector.all("c-one"), SlotSelector.bySlot("c-one", 1), null, Integer.MAX_VALUE, false);
        assertEquals(20, result.moved);
        assertNull(
            ((FakeSlot) chest.slots()
                .get(0)).stack);
        assertStack(
            coal(30),
            ((FakeSlot) chest.slots()
                .get(1)).stack);
    }

    @Test
    public void machinePartKindsRequireRole() {
        for (String kind : Arrays.asList("hatch", "bus", "controller")) {
            FakeWorldGateway gw = new FakeWorldGateway();
            FakeContainer part = new FakeContainer(kind + "-1", kind, kind, new Pos(0, 1, 2, 3));
            FakeSlot out = part.addSlot(kind + "-1", 0, Roles.OUTPUT, coke(5));
            FakeContainer chest = TestData.chest("c-dst", 0, 0, 64, 0, (ItemStackData) null);
            gw.add(part)
                .add(chest);
            TransferService service = new TransferService(gw, ItemLookup.empty());
            assertRpcCode(
                -32602,
                () -> service.transfer(
                    SlotSelector.all(kind + "-1"),
                    SlotSelector.all("c-dst"),
                    null,
                    Integer.MAX_VALUE,
                    false));
            assertRpcCode(
                -32602,
                () -> service.transfer(
                    SlotSelector.bySlot(kind + "-1", 0),
                    SlotSelector.all("c-dst"),
                    null,
                    Integer.MAX_VALUE,
                    false));
            TransferResult moved = service.transfer(
                SlotSelector.byRole(kind + "-1", Roles.OUTPUT),
                SlotSelector.all("c-dst"),
                null,
                Integer.MAX_VALUE,
                false);
            assertEquals(5, moved.moved);
            assertNull(out.stack);
            assertStack(
                coke(5),
                ((FakeSlot) chest.slots()
                    .get(0)).stack);
        }
    }
}
