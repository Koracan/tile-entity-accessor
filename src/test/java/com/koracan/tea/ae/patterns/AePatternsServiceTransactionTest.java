package com.koracan.tea.ae.patterns;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import java.util.Arrays;

import org.junit.Test;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.koracan.tea.ae.AeStoredResource;
import com.koracan.tea.model.ErrorCodes;
import com.koracan.tea.model.ItemLookup;
import com.koracan.tea.model.ItemStackData;
import com.koracan.tea.model.Pos;
import com.koracan.tea.model.TeaException;
import com.koracan.tea.rpc.RpcException;

public class AePatternsServiceTransactionTest {

    private static final String NET = "n-0000000000000001";
    private static final String NODE = "p-aaaaaaaaaaaaaaaa";
    private static final String NON_PROVIDER = "p-eeeeeeeeeeeeeeee";
    private static final String UNKNOWN = "p-ffffffffffffffff";
    private static final String SPEC_CRAFTING = "{\"type\":\"crafting\",\"inputs\":[{\"item\":\"minecraft:log\"},null,null,null,null,null,null,null,null],\"substitutes\":true}";
    private static final String SPEC_PROCESSING = "{\"type\":\"processing\",\"inputs\":[{\"fluid\":\"water\",\"amount\":1000}],\"outputs\":[{\"item\":\"minecraft:diamond\"}]}";

    private static JsonObject json(String text) {
        return new JsonParser().parse(text)
            .getAsJsonObject();
    }

    private static AeStoredResource item(String id, String display, long count) {
        return AeStoredResource.item(new ItemStackData(id, 0, 1, display, null, ""), count, false);
    }

    private static PatternViewData newView() {
        return new PatternViewData(
            "crafting",
            Arrays.asList(item("minecraft:log", "Oak Wood", 1L)),
            Arrays.asList(item("minecraft:planks", "Oak Wood Planks", 4L)),
            true,
            false,
            true);
    }

    private static PatternViewData oldView() {
        return new PatternViewData(
            "processing",
            Arrays.asList(item("minecraft:cobblestone", "Cobblestone", 1L)),
            Arrays.asList(item("minecraft:stone", "Stone", 1L)),
            false,
            true,
            true);
    }

    private static FakePatternAccess fixture() {
        FakePatternAccess access = new FakePatternAccess();
        access.addProvider(NET, NODE, new Pos(0, 1, 2, 3), -1, "TileInterface", "ME Interface", 9);
        access.addNonProviderNode(NET, NON_PROVIDER);
        return access;
    }

    private static AePatternsService service(FakePatternAccess access) {
        return new AePatternsService(access, ItemLookup.empty());
    }

    private static JsonObject addParams(String extra) {
        return json("{\"provider\":\"" + NODE + "\"" + extra + ",\"spec\":" + SPEC_CRAFTING + "}");
    }

    @Test
    public void addValidatesSpecAndProviderBeforeAnyMutation() {
        FakePatternAccess access = fixture();
        AePatternsService service = service(access);
        assertInvalidRpc(service, json("{\"provider\":\"" + NODE + "\",\"spec\":{\"type\":\"bogus\"}}"));
        assertInvalidRpc(service, json("{\"provider\":\"" + NODE + "\"}"));
        assertInvalidRpc(service, json("{\"provider\":\"" + NODE + "\",\"slot\":-1,\"spec\":" + SPEC_CRAFTING + "}"));
        assertInvalidRpc(
            service,
            json("{\"provider\":\"" + NODE + "\",\"replace\":\"yes\",\"spec\":" + SPEC_CRAFTING + "}"));
        assertEquals(0, access.encodeCalls);
        assertEquals(0, access.setSlotCalls);
        assertEquals(0, access.blankConsumeAttempts);

        assertTea(
            service,
            json("{\"provider\":\"" + UNKNOWN + "\",\"spec\":" + SPEC_CRAFTING + "}"),
            ErrorCodes.UNKNOWN_HANDLE);
        assertTea(
            service,
            json("{\"provider\":\"" + NON_PROVIDER + "\",\"spec\":" + SPEC_CRAFTING + "}"),
            ErrorCodes.UNSUPPORTED);
        assertEquals(0, access.encodeCalls);
        assertEquals(0, access.setSlotCalls);

        access.encodeFailure = new TeaException(ErrorCodes.BAD_STATE, "recipe missing");
        assertTea(service, addParams(""), ErrorCodes.BAD_STATE);
        assertEquals(1, access.encodeCalls);
        assertEquals(0, access.setSlotCalls);
    }

    @Test
    public void addUsesFirstEmptySlotAndReturnsStoredPatternView() {
        FakePatternAccess access = fixture();
        access.blanks = 1;
        access.nextEncodedView = newView();
        FakePatternAccess.Token old = access.setProviderSlot(NODE, 0, "old", oldView());
        AePatternsService service = service(access);

        JsonObject result = service.patternsAdd(addParams(""));
        assertEquals(
            NODE,
            result.get("provider")
                .getAsString());
        assertEquals(
            1,
            result.get("slot")
                .getAsInt());
        JsonObject pattern = result.getAsJsonObject("pattern");
        assertEquals(
            "crafting",
            pattern.get("type")
                .getAsString());
        assertTrue(
            pattern.get("substitutes")
                .getAsBoolean());
        assertTrue(
            pattern.get("valid")
                .getAsBoolean());
        assertEquals(
            4L,
            pattern.getAsJsonArray("outputs")
                .get(0)
                .getAsJsonObject()
                .get("count")
                .getAsLong());

        assertEquals(1, access.encodeCalls);
        assertEquals("crafting", access.lastSpec.type);
        assertEquals(9, access.lastSpec.inputs.size());
        assertTrue(access.lastSpec.substitutes);
        assertEquals(1, access.setSlotCalls);
        FakePatternAccess.SlotState slot0 = access.slotState(NODE, 0);
        assertSame(old, slot0.item);
        FakePatternAccess.SlotState slot1 = access.slotState(NODE, 1);
        assertTrue(slot1.listed);
        assertEquals("encoded-1", ((FakePatternAccess.Token) slot1.item).name);
        assertEquals(0, access.blanks);
        assertEquals(1, access.blankConsumes);
        assertEquals(0, access.networkAcceptCalls);
    }

    @Test
    public void addFailsWhenNoEmptySlotOrSlotOutOfRange() {
        FakePatternAccess access = fixture();
        access.blanks = 1;
        for (int i = 0; i < 9; i++) {
            access.setProviderSlot(NODE, i, "slot-" + i, oldView());
        }
        AePatternsService service = service(access);
        assertTea(service, addParams(""), ErrorCodes.BAD_STATE);
        assertEquals(0, access.setSlotCalls);
        assertEquals(1, access.blanks);

        FakePatternAccess fresh = fixture();
        fresh.blanks = 1;
        AePatternsService freshService = service(fresh);
        assertInvalidRpc(freshService, addParams(",\"slot\":9"));
        assertInvalidRpc(freshService, addParams(",\"slot\":-2"));
        assertEquals(0, fresh.setSlotCalls);
    }

    @Test
    public void addExplicitOccupiedSlotRequiresReplaceFlag() {
        FakePatternAccess access = fixture();
        access.blanks = 1;
        FakePatternAccess.Token old = access.setProviderSlot(NODE, 0, "old", oldView());
        AePatternsService service = service(access);
        assertTea(service, addParams(",\"slot\":0"), ErrorCodes.BAD_STATE);
        assertTea(service, addParams(",\"slot\":0,\"replace\":false"), ErrorCodes.BAD_STATE);
        assertEquals(0, access.setSlotCalls);
        assertEquals(0, access.networkAcceptCalls);
        assertEquals(1, access.blanks);
        assertSame(old, access.slotState(NODE, 0).item);

        access.nextEncodedView = newView();
        JsonObject result = service.patternsAdd(addParams(",\"slot\":0,\"replace\":true"));
        assertEquals(
            0,
            result.get("slot")
                .getAsInt());
        assertEquals(1, access.setSlotCalls);
        assertEquals(0, access.blanks);
        assertEquals(1, access.networkAcceptCalls);
        assertEquals(1, access.networkAccepted.size());
        assertSame(old, access.networkAccepted.get(0));
        assertTrue(access.slotState(NODE, 0).listed);
    }

    @Test
    public void addMissingBlankPatternFailsNotFoundWithoutMutation() {
        FakePatternAccess access = fixture();
        access.blanks = 0;
        AePatternsService service = service(access);
        assertTea(service, addParams(""), ErrorCodes.NOT_FOUND);
        assertEquals(1, access.encodeCalls);
        assertEquals(0, access.setSlotCalls);
        assertEquals(0, access.blankConsumeAttempts);
        assertEquals(0, access.networkAcceptCalls);
        assertNull(access.slotState(NODE, 0).item);
    }

    @Test
    public void addReplaceFailsWithoutChangeWhenNetworkRejectsOldPattern() {
        FakePatternAccess access = fixture();
        access.blanks = 1;
        FakePatternAccess.Token old = access.setProviderSlot(NODE, 0, "old", oldView());
        access.networkCanAcceptResult = false;
        AePatternsService service = service(access);
        assertTea(service, addParams(",\"slot\":0,\"replace\":true"), ErrorCodes.BAD_STATE);
        assertEquals(1, access.networkCanAcceptCalls);
        assertEquals(0, access.setSlotCalls);
        assertEquals(0, access.networkAcceptCalls);
        assertEquals(1, access.blanks);
        assertSame(old, access.slotState(NODE, 0).item);
        assertTrue(access.slotState(NODE, 0).listed);
    }

    @Test
    public void addRollsBackSlotWhenPatternIsNotRecognized() {
        FakePatternAccess access = fixture();
        access.blanks = 1;
        access.nextEncodedView = newView();
        access.recognitionFails = true;
        AePatternsService service = service(access);
        assertTea(service, addParams(""), ErrorCodes.BAD_STATE);
        assertEquals(2, access.setSlotHistory.size());
        assertNotNull(access.setSlotHistory.get(0).item);
        assertNull(access.setSlotHistory.get(1).item);
        assertNull(access.slotState(NODE, 0).item);
        assertFalse(access.slotState(NODE, 0).listed);
        assertEquals(1, access.blanks);
        assertEquals(0, access.blankConsumeAttempts);
        assertEquals(0, access.networkAcceptCalls);

        FakePatternAccess replacing = fixture();
        replacing.blanks = 1;
        replacing.nextEncodedView = newView();
        FakePatternAccess.Token old = replacing.setProviderSlot(NODE, 0, "old", oldView());
        replacing.recognitionFails = true;
        AePatternsService replacingService = service(replacing);
        assertTea(replacingService, addParams(",\"slot\":0,\"replace\":true"), ErrorCodes.BAD_STATE);
        assertEquals(2, replacing.setSlotHistory.size());
        assertSame(old, replacing.slotState(NODE, 0).item);
        assertTrue(replacing.slotState(NODE, 0).listed);
        assertEquals(1, replacing.blanks);
        assertEquals(0, replacing.networkAcceptCalls);
    }

    @Test
    public void addRestoresBlankAndSlotWhenBlankConsumptionFails() {
        FakePatternAccess access = fixture();
        access.blanks = 1;
        access.nextEncodedView = newView();
        access.blankConsumeFails = true;
        AePatternsService service = service(access);
        assertTea(service, addParams(""), ErrorCodes.BAD_STATE);
        assertEquals(2, access.setSlotHistory.size());
        assertNull(access.slotState(NODE, 0).item);
        assertFalse(access.slotState(NODE, 0).listed);
        assertEquals(1, access.blankConsumeAttempts);
        assertEquals(0, access.blankRestores);
        assertEquals(1, access.blanks);
        assertEquals(0, access.networkAcceptCalls);
    }

    @Test
    public void addRollsBackReplacementAndBlankWhenOldPatternInjectionFails() {
        FakePatternAccess access = fixture();
        access.blanks = 1;
        access.nextEncodedView = newView();
        FakePatternAccess.Token old = access.setProviderSlot(NODE, 0, "old", oldView());
        access.networkCanAcceptResult = true;
        access.networkAcceptResult = false;
        AePatternsService service = service(access);
        assertTea(service, addParams(",\"slot\":0,\"replace\":true"), ErrorCodes.BAD_STATE);
        assertEquals(1, access.networkAcceptCalls);
        assertEquals(2, access.setSlotHistory.size());
        assertSame(old, access.slotState(NODE, 0).item);
        assertTrue(access.slotState(NODE, 0).listed);
        assertEquals(1, access.blankConsumes);
        assertEquals(1, access.blankRestores);
        assertEquals(1, access.blanks);
    }

    @Test
    public void addSupportsProcessingFluidPattern() {
        FakePatternAccess access = fixture();
        access.blanks = 1;
        access.nextEncodedView = oldView();
        AePatternsService service = service(access);
        JsonObject result = service
            .patternsAdd(json("{\"provider\":\"" + NODE + "\",\"spec\":" + SPEC_PROCESSING + "}"));
        assertEquals(
            0,
            result.get("slot")
                .getAsInt());
        assertEquals("processing", access.lastSpec.type);
        assertEquals(1, access.lastSpec.inputs.size());
        assertEquals(1, access.lastSpec.outputs.size());
        assertEquals(
            "water",
            access.lastSpec.inputs.get(0)
                .get("fluid")
                .getAsString());
    }

    @Test
    public void removeValidatesSlotProviderAndSelector() {
        FakePatternAccess access = fixture();
        AePatternsService service = service(access);
        assertTea(service, json("{\"provider\":\"" + NODE + "\",\"slot\":0}"), ErrorCodes.NOT_FOUND);
        assertInvalidRpc(service, json("{\"provider\":\"" + NODE + "\"}"));
        assertInvalidRpc(service, json("{\"provider\":\"" + NODE + "\",\"slot\":-1}"));
        assertInvalidRpc(service, json("{\"provider\":\"" + NODE + "\",\"slot\":9}"));
        assertTea(service, json("{\"provider\":\"" + UNKNOWN + "\",\"slot\":0}"), ErrorCodes.UNKNOWN_HANDLE);
        assertTea(service, json("{\"provider\":\"" + NON_PROVIDER + "\",\"slot\":0}"), ErrorCodes.UNSUPPORTED);
        assertInvalidRpc(service, json("{\"provider\":\"" + NODE + "\",\"slot\":0,\"to\":{\"port\":0}}"));
        assertInvalidRpc(
            service,
            json("{\"provider\":\"" + NODE + "\",\"slot\":0,\"to\":{\"handle\":\"c-1\",\"slot\":0,\"port\":0}}"));
        assertInvalidRpc(
            service,
            json("{\"provider\":\"" + NODE + "\",\"slot\":0,\"to\":{\"handle\":\"c-1\",\"slot\":-1}}"));
        assertInvalidRpc(
            service,
            json("{\"provider\":\"" + NODE + "\",\"slot\":0,\"to\":{\"handle\":\"c-1\",\"role\":\"\"}}"));
        assertInvalidRpc(service, json("{\"provider\":\"" + NODE + "\",\"slot\":0,\"to\":\"chest\"}"));
        assertEquals(0, access.setSlotCalls);
        assertEquals(0, access.worldCanAcceptCalls);
    }

    @Test
    public void removeDeliversEncodedPatternToNetworkByDefault() {
        FakePatternAccess access = fixture();
        FakePatternAccess.Token old = access.setProviderSlot(NODE, 0, "old", oldView());
        AePatternsService service = service(access);
        JsonObject result = service.patternsRemove(json("{\"provider\":\"" + NODE + "\",\"slot\":0}"));
        JsonObject removed = result.getAsJsonObject("removed");
        assertEquals(
            "processing",
            removed.get("type")
                .getAsString());
        assertFalse(
            removed.get("substitutes")
                .getAsBoolean());
        assertTrue(
            removed.get("beSubstitute")
                .getAsBoolean());
        assertTrue(
            removed.get("valid")
                .getAsBoolean());
        assertEquals(
            "minecraft:cobblestone",
            removed.getAsJsonArray("inputs")
                .get(0)
                .getAsJsonObject()
                .get("item")
                .getAsString());
        assertEquals(1, access.setSlotCalls);
        assertNull(access.slotState(NODE, 0).item);
        assertFalse(access.slotState(NODE, 0).listed);
        assertEquals(1, access.networkCanAcceptCalls);
        assertEquals(1, access.networkAcceptCalls);
        assertEquals(1, access.networkAccepted.size());
        assertSame(old, access.networkAccepted.get(0));
        assertEquals(0, access.worldAcceptCalls);
    }

    @Test
    public void removeFailsWithoutChangeWhenNetworkCannotAccept() {
        FakePatternAccess access = fixture();
        FakePatternAccess.Token old = access.setProviderSlot(NODE, 0, "old", oldView());
        access.networkCanAcceptResult = false;
        AePatternsService service = service(access);
        assertTea(service, json("{\"provider\":\"" + NODE + "\",\"slot\":0}"), ErrorCodes.BAD_STATE);
        assertEquals(0, access.setSlotCalls);
        assertEquals(0, access.networkAcceptCalls);
        assertSame(old, access.slotState(NODE, 0).item);
        assertTrue(access.slotState(NODE, 0).listed);
    }

    @Test
    public void removeToWorldSelectionDeliversAfterClearing() {
        FakePatternAccess access = fixture();
        FakePatternAccess.Token old = access.setProviderSlot(NODE, 0, "old", oldView());
        AePatternsService service = service(access);
        JsonObject result = service.patternsRemove(
            json("{\"provider\":\"" + NODE + "\",\"slot\":0,\"to\":{\"handle\":\"c-0000000000000001\",\"slot\":2}}"));
        assertTrue(
            result.getAsJsonObject("removed")
                .get("valid")
                .getAsBoolean());
        assertEquals(1, access.setSlotCalls);
        assertNull(access.slotState(NODE, 0).item);
        assertEquals(1, access.worldCanAcceptCalls);
        assertEquals(1, access.worldAcceptCalls);
        assertEquals(1, access.worldAccepted.size());
        assertSame(old, access.worldAccepted.get(0));
        assertEquals("c-0000000000000001", access.lastWorldSelector.handle);
        assertEquals(Integer.valueOf(2), access.lastWorldSelector.slot);
        assertEquals(0, access.networkAcceptCalls);
    }

    @Test
    public void removeToWorldPrecheckFailureKeepsSlot() {
        FakePatternAccess access = fixture();
        FakePatternAccess.Token old = access.setProviderSlot(NODE, 0, "old", oldView());
        access.worldCanAcceptResult = false;
        AePatternsService service = service(access);
        assertTea(
            service,
            json("{\"provider\":\"" + NODE + "\",\"slot\":0,\"to\":{\"handle\":\"c-1\",\"role\":\"storage\"}}"),
            ErrorCodes.BAD_STATE);
        assertEquals(0, access.setSlotCalls);
        assertEquals(0, access.worldAcceptCalls);
        assertSame(old, access.slotState(NODE, 0).item);
        assertTrue(access.slotState(NODE, 0).listed);

        access.worldCanAcceptResult = true;
        access.worldCanAcceptFailure = new TeaException(ErrorCodes.UNKNOWN_HANDLE, "unknown container");
        access.worldAcceptCalls = 0;
        assertTea(
            service,
            json("{\"provider\":\"" + NODE + "\",\"slot\":0,\"to\":{\"handle\":\"c-1\",\"role\":\"storage\"}}"),
            ErrorCodes.UNKNOWN_HANDLE);
        assertEquals(0, access.setSlotCalls);
        assertEquals(0, access.worldAcceptCalls);
        assertSame(old, access.slotState(NODE, 0).item);
    }

    @Test
    public void removeRollsBackSlotWhenDeliveryOrClearVerificationFails() {
        FakePatternAccess access = fixture();
        FakePatternAccess.Token old = access.setProviderSlot(NODE, 0, "old", oldView());
        access.worldAcceptResult = false;
        AePatternsService service = service(access);
        assertTea(
            service,
            json("{\"provider\":\"" + NODE + "\",\"slot\":0,\"to\":{\"handle\":\"c-1\",\"slot\":0}}"),
            ErrorCodes.BAD_STATE);
        assertEquals(2, access.setSlotHistory.size());
        assertNull(access.setSlotHistory.get(0).item);
        assertSame(old, access.setSlotHistory.get(1).item);
        assertSame(old, access.slotState(NODE, 0).item);
        assertTrue(access.slotState(NODE, 0).listed);
        assertEquals(1, access.worldAcceptCalls);

        FakePatternAccess clearFail = fixture();
        FakePatternAccess.Token old2 = clearFail.setProviderSlot(NODE, 0, "old", oldView());
        clearFail.clearVerificationFails = true;
        AePatternsService clearFailService = service(clearFail);
        assertTea(clearFailService, json("{\"provider\":\"" + NODE + "\",\"slot\":0}"), ErrorCodes.BAD_STATE);
        assertEquals(2, clearFail.setSlotHistory.size());
        assertSame(old2, clearFail.slotState(NODE, 0).item);
        assertTrue(clearFail.slotState(NODE, 0).listed);
        assertEquals(0, clearFail.networkAcceptCalls);

        FakePatternAccess networkFail = fixture();
        FakePatternAccess.Token old3 = networkFail.setProviderSlot(NODE, 0, "old", oldView());
        networkFail.networkCanAcceptResult = true;
        networkFail.networkAcceptResult = false;
        AePatternsService networkFailService = service(networkFail);
        assertTea(networkFailService, json("{\"provider\":\"" + NODE + "\",\"slot\":0}"), ErrorCodes.BAD_STATE);
        assertEquals(1, networkFail.networkAcceptCalls);
        assertEquals(2, networkFail.setSlotHistory.size());
        assertSame(old3, networkFail.slotState(NODE, 0).item);
        assertTrue(networkFail.slotState(NODE, 0).listed);
    }

    private static void assertInvalidRpc(AePatternsService service, JsonObject params) {
        try {
            if (params.has("spec") || params.has("provider")) {
                if (params.has("slot") && params.has("to")) {
                    service.patternsRemove(params);
                } else if (params.has("to")) {
                    service.patternsRemove(params);
                } else {
                    service.patternsAdd(params);
                }
            } else {
                service.patternsAdd(params);
            }
            fail("expected RpcException");
        } catch (RpcException e) {
            assertEquals(-32602, e.code);
        }
    }

    private static void assertTea(AePatternsService service, JsonObject params, int expectedCode) {
        try {
            if (params.has("to")) {
                if (params.has("slot") && params.has("provider") && params.has("spec")) {
                    service.patternsAdd(params);
                } else {
                    service.patternsRemove(params);
                }
            } else if (params.has("spec")) {
                service.patternsAdd(params);
            } else if (params.has("provider") && params.has("slot")) {
                service.patternsRemove(params);
            } else {
                service.patternsAdd(params);
            }
            fail("expected TeaException");
        } catch (TeaException e) {
            assertEquals(expectedCode, e.code);
        }
    }
}
