package com.koracan.tea.craft;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import org.junit.Test;

import com.google.gson.JsonObject;
import com.koracan.tea.core.SlotSelector;
import com.koracan.tea.model.ErrorCodes;
import com.koracan.tea.model.ItemLookup;
import com.koracan.tea.model.ItemStackData;
import com.koracan.tea.model.Pos;
import com.koracan.tea.model.Roles;
import com.koracan.tea.model.TeaException;
import com.koracan.tea.rpc.RpcException;

public class ToolRedemptionServiceTest {

    private static JsonObject longTag(long value) {
        JsonObject tag = new JsonObject();
        tag.addProperty("type", "long");
        tag.addProperty("value", Long.toString(value));
        return tag;
    }

    private static ItemStackData gtSaw(long maxDamage, long damage) {
        JsonObject statsValue = new JsonObject();
        statsValue.add("MaxDamage", longTag(maxDamage));
        statsValue.add("Damage", longTag(damage));
        JsonObject stats = new JsonObject();
        stats.addProperty("type", "compound");
        stats.add("value", statsValue);
        JsonObject rootValue = new JsonObject();
        rootValue.add("GT.ToolStats", stats);
        JsonObject root = new JsonObject();
        root.addProperty("type", "compound");
        root.add("value", rootValue);
        return new ItemStackData(ToolRedemption.GT_TOOL_ITEM, 10, 1, "", root, "digest");
    }

    private static ItemStackData singleUseSaw(int count) {
        return new ItemStackData(ToolRedemption.SINGLE_USE_TOOL_ITEM, 7, count, "", null, "");
    }

    private static Fakes.FakeContainer chest(int slots) {
        Fakes.FakeContainer chest = new Fakes.FakeContainer("c-chest", "chest", "Chest", new Pos(0, 64, 0, 0), null);
        for (int i = 0; i < slots; i++) chest.addSlot(i, Roles.STORAGE, null);
        return chest;
    }

    private static void expectCode(int code, RunnableWithException action) throws Exception {
        try {
            action.run();
            fail("expected TeaException " + code);
        } catch (TeaException e) {
            assertEquals(code, e.code);
        }
    }

    private interface RunnableWithException {

        void run() throws Exception;
    }

    @Test
    public void redeemsToolIntoSourceSlotByDefault() throws Exception {
        Fakes.FakeWorldGateway gateway = new Fakes.FakeWorldGateway();
        Fakes.FakeContainer chest = gateway.add(chest(9));
        chest.slot(2).stack = gtSaw(10000L, 1000L);
        ToolRedemptionService service = new ToolRedemptionService(gateway);
        ToolRedemptionService.Result result = service.redeem(SlotSelector.bySlot("c-chest", 2), null, false);
        assertEquals(45, result.redemption.uses);
        assertEquals(45, result.redemption.redeemed.count);
        ItemStackData after = chest.slot(2).stack;
        assertNotNull(after);
        assertEquals(ToolRedemption.SINGLE_USE_TOOL_ITEM, after.item);
        assertEquals(7, after.meta);
        assertEquals(45, after.count);
        JsonObject json = CraftViews.toolRedemption(result, ItemLookup.empty());
        assertTrue(
            json.get("redeemed")
                .getAsJsonObject()
                .get("count")
                .getAsInt() == 45);
        assertEquals(
            45,
            json.get("uses")
                .getAsInt());
        assertEquals(
            "c-chest",
            json.getAsJsonObject("source")
                .get("handle")
                .getAsString());
    }

    @Test
    public void dryRunDoesNotMutateSlots() throws Exception {
        Fakes.FakeWorldGateway gateway = new Fakes.FakeWorldGateway();
        Fakes.FakeContainer chest = gateway.add(chest(9));
        ItemStackData tool = gtSaw(10000L, 1000L);
        chest.slot(0).stack = tool;
        ToolRedemptionService service = new ToolRedemptionService(gateway);
        ToolRedemptionService.Result result = service.redeem(SlotSelector.bySlot("c-chest", 0), null, true);
        assertTrue(result.dryRun);
        assertEquals(45, result.redemption.uses);
        assertEquals(tool, chest.slot(0).stack);
        assertEquals(ToolRedemption.GT_TOOL_ITEM, chest.slot(0).stack.item);
    }

    @Test
    public void spillsRedeemedToolsAcrossDestinationSlots() throws Exception {
        Fakes.FakeWorldGateway gateway = new Fakes.FakeWorldGateway();
        Fakes.FakeContainer chest = gateway.add(chest(3));
        chest.slot(0).stack = gtSaw(20000L, 0L);
        ToolRedemptionService service = new ToolRedemptionService(gateway);
        ToolRedemptionService.Result result = service.redeem(SlotSelector.bySlot("c-chest", 0), null, false);
        assertEquals(100, result.redemption.uses);
        assertEquals(64, chest.slot(0).stack.count);
        assertEquals(36, chest.slot(1).stack.count);
        assertNull(chest.slot(2).stack);
        assertEquals(ToolRedemption.SINGLE_USE_TOOL_ITEM, chest.slot(1).stack.item);
    }

    @Test
    public void explicitDestinationMergesWithExistingSingleUseTools() throws Exception {
        Fakes.FakeWorldGateway gateway = new Fakes.FakeWorldGateway();
        Fakes.FakeContainer chest = gateway.add(chest(9));
        chest.slot(0).stack = gtSaw(10000L, 1000L);
        chest.slot(5).stack = singleUseSaw(2);
        ToolRedemptionService service = new ToolRedemptionService(gateway);
        service.redeem(SlotSelector.bySlot("c-chest", 0), SlotSelector.bySlot("c-chest", 5), false);
        assertNull(chest.slot(0).stack);
        assertEquals(47, chest.slot(5).stack.count);
        assertEquals(ToolRedemption.SINGLE_USE_TOOL_ITEM, chest.slot(5).stack.item);
    }

    @Test
    public void insufficientCapacityLeavesEverythingUnchanged() throws Exception {
        Fakes.FakeWorldGateway gateway = new Fakes.FakeWorldGateway();
        final Fakes.FakeContainer chest = gateway.add(chest(1));
        chest.slot(0).capacity = 4;
        final ItemStackData tool = gtSaw(10000L, 1000L);
        chest.slot(0).stack = tool;
        final ToolRedemptionService service = new ToolRedemptionService(gateway);
        expectCode(ErrorCodes.BAD_STATE, new RunnableWithException() {

            @Override
            public void run() throws Exception {
                service.redeem(SlotSelector.bySlot("c-chest", 0), null, false);
            }
        });
        assertEquals(tool, chest.slot(0).stack);
    }

    @Test
    public void writeFailureRollsBackAllSlotsWithNote() throws Exception {
        Fakes.FakeWorldGateway gateway = new Fakes.FakeWorldGateway();
        final Fakes.FakeContainer chest = gateway.add(chest(3));
        final ItemStackData tool = gtSaw(20000L, 0L);
        chest.slot(0).stack = tool;
        chest.slot(1).setFailures = 1;
        final ToolRedemptionService service = new ToolRedemptionService(gateway);
        try {
            service.redeem(SlotSelector.bySlot("c-chest", 0), null, false);
            fail("expected write failure");
        } catch (TeaException e) {
            assertEquals(ErrorCodes.INTERNAL, e.code);
            assertTrue(
                e.getMessage(),
                e.getMessage()
                    .contains("rolled back"));
        }
        assertEquals(tool, chest.slot(0).stack);
        assertNull(chest.slot(1).stack);
    }

    @Test
    public void rejectsEmptyNonExtractableAndAmbiguousSources() throws Exception {
        final Fakes.FakeWorldGateway gateway = new Fakes.FakeWorldGateway();
        final Fakes.FakeContainer chest = gateway.add(chest(3));
        final ToolRedemptionService service = new ToolRedemptionService(gateway);
        expectCode(ErrorCodes.BAD_STATE, new RunnableWithException() {

            @Override
            public void run() throws Exception {
                service.redeem(SlotSelector.bySlot("c-chest", 0), null, false);
            }
        });
        chest.slot(0).stack = gtSaw(10000L, 1000L);
        chest.slot(0).canExtract = false;
        expectCode(ErrorCodes.BAD_STATE, new RunnableWithException() {

            @Override
            public void run() throws Exception {
                service.redeem(SlotSelector.bySlot("c-chest", 0), null, false);
            }
        });
        try {
            service.redeem(new SlotSelector("c-chest", null, Roles.ALL), null, false);
            fail("expected invalid params");
        } catch (RpcException e) {
            assertEquals(-32602, e.code);
        }
        expectCode(ErrorCodes.UNKNOWN_HANDLE, new RunnableWithException() {

            @Override
            public void run() throws Exception {
                service.redeem(SlotSelector.bySlot("c-missing", 0), null, false);
            }
        });
    }
}
