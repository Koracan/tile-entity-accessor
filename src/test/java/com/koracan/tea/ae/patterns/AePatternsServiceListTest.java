package com.koracan.tea.ae.patterns;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import java.util.Arrays;

import org.junit.Test;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.koracan.tea.ae.AeStoredResource;
import com.koracan.tea.model.ErrorCodes;
import com.koracan.tea.model.FluidStackData;
import com.koracan.tea.model.ItemStackData;
import com.koracan.tea.model.Pos;
import com.koracan.tea.model.TeaException;
import com.koracan.tea.rpc.RpcException;

public class AePatternsServiceListTest {

    private static final String NET = "n-0000000000000001";
    private static final String OTHER_NET = "n-0000000000000002";
    private static final String NODE_A = "p-aaaaaaaaaaaaaaaa";
    private static final String NODE_B = "p-bbbbbbbbbbbbbbbb";
    private static final String NODE_C = "p-cccccccccccccccc";
    private static final String NODE_OTHER = "p-dddddddddddddddd";
    private static final String NODE_NON_PROVIDER = "p-eeeeeeeeeeeeeeee";

    private static JsonObject json(String text) {
        return new JsonParser().parse(text)
            .getAsJsonObject();
    }

    private static AeStoredResource item(String id, int meta, String display, long count) {
        return AeStoredResource.item(new ItemStackData(id, meta, 1, display, null, ""), count, false);
    }

    private static AeStoredResource fluid(String id, String display, long amount) {
        return AeStoredResource.fluid(new FluidStackData(id, 1, display), amount, false);
    }

    private static PatternViewData craftingView() {
        return new PatternViewData(
            "crafting",
            Arrays.asList(
                item("minecraft:iron_ingot", 0, "Iron Ingot", 1L),
                item("minecraft:iron_ingot", 0, "Iron Ingot", 2L)),
            Arrays.asList(item("minecraft:stick", 0, "Stick", 4L)),
            true,
            false,
            true);
    }

    private static PatternViewData processingView() {
        return new PatternViewData(
            "processing",
            Arrays.asList(fluid("water", "Water", 1000L)),
            Arrays.asList(fluid("lava", "Lava", 250L)),
            false,
            true,
            true);
    }

    private static PatternViewData invalidView() {
        return new PatternViewData(
            "processing",
            Arrays.asList(item("minecraft:coal", 0, "Coal", 1L)),
            null,
            false,
            false,
            false);
    }

    private static FakePatternAccess fixture() {
        FakePatternAccess access = new FakePatternAccess();
        access.addNonProviderNode(NET, NODE_NON_PROVIDER);

        FakePatternAccess.ProviderState c = access
            .addProvider(NET, NODE_C, new Pos(0, 5, 1, 1), -1, "TileInterface", "ME Interface C", 9);
        c.slots.get(0).item = new FakePatternAccess.Token(
            "c0",
            new PatternViewData(
                "processing",
                Arrays.asList(item("minecraft:diamond", 0, "Diamond", 1L)),
                Arrays.asList(item("minecraft:emerald", 0, "Emerald", 1L)),
                false,
                false,
                true));
        c.slots.get(0).view = c.slots.get(0).item.view;
        c.slots.get(0).listed = true;

        FakePatternAccess.ProviderState a = access
            .addProvider(NET, NODE_A, new Pos(0, 1, 2, 3), -1, "TileInterface", "ME Interface", 9);
        access.setProviderSlot(NODE_A, 0, "a0", craftingView());
        access.setProviderSlot(NODE_A, 4, "a4", processingView());
        access.setProviderSlot(NODE_A, 8, "a8", invalidView());

        FakePatternAccess.ProviderState b = access
            .addProvider(NET, NODE_B, new Pos(0, 1, 2, 3), 2, "PartInterface", "ME Interface Part", 9);
        access.setProviderSlot(
            NODE_B,
            2,
            "b2",
            new PatternViewData(
                "processing",
                Arrays.asList(item("minecraft:coal", 0, "Coal", 3L)),
                Arrays.asList(item("minecraft:diamond", 0, "Diamond", 1L)),
                false,
                false,
                true));
        a.slots.get(4).listed = true;

        access.addProvider(OTHER_NET, NODE_OTHER, new Pos(1, 0, 0, 0), -1, "TileInterface", "Other", 9);
        return access;
    }

    private static PatternsServiceAdapter service(FakePatternAccess access) {
        return new PatternsServiceAdapter(access);
    }

    @Test
    public void providersListSortsAndRendersShape() {
        PatternsServiceAdapter service = service(fixture());
        JsonObject result = service.providersList(json("{\"handle\":\"" + NET + "\"}"));
        JsonArray providers = result.getAsJsonArray("providers");
        assertEquals(3, providers.size());
        assertEquals(
            0,
            result.get("dim")
                .getAsInt());
        assertFalse(result.has("nextCursor"));
        JsonArray a = providers.get(0)
            .getAsJsonArray();
        assertEquals(
            NODE_A,
            a.get(0)
                .getAsString());
        JsonArray aPos = a.get(1)
            .getAsJsonArray();
        assertEquals(3, aPos.size());
        assertEquals(
            1,
            aPos.get(0)
                .getAsInt());
        assertEquals(
            2,
            aPos.get(1)
                .getAsInt());
        assertEquals(
            3,
            aPos.get(2)
                .getAsInt());
        assertEquals(
            "",
            a.get(2)
                .getAsString());
        assertEquals(
            "TileInterface",
            a.get(3)
                .getAsString());
        assertEquals(
            "ME Interface",
            a.get(4)
                .getAsString());
        assertEquals(
            9,
            a.get(5)
                .getAsInt());
        assertEquals(
            3,
            a.get(6)
                .getAsInt());

        JsonArray b = providers.get(1)
            .getAsJsonArray();
        assertEquals(
            NODE_B,
            b.get(0)
                .getAsString());
        assertEquals(
            "north",
            b.get(2)
                .getAsString());
        assertEquals(
            "PartInterface",
            b.get(3)
                .getAsString());
        assertEquals(
            "ME Interface Part",
            b.get(4)
                .getAsString());
        assertEquals(
            1,
            b.get(6)
                .getAsInt());

        JsonArray c = providers.get(2)
            .getAsJsonArray();
        assertEquals(
            NODE_C,
            c.get(0)
                .getAsString());
        JsonArray cPos = c.get(1)
            .getAsJsonArray();
        assertEquals(3, cPos.size());
        assertEquals(
            5,
            cPos.get(0)
                .getAsInt());
        assertEquals(
            1,
            cPos.get(1)
                .getAsInt());
        assertEquals(
            1,
            cPos.get(2)
                .getAsInt());
        assertEquals(
            "ME Interface C",
            c.get(4)
                .getAsString());
        assertEquals(
            1,
            c.get(6)
                .getAsInt());
    }

    @Test
    public void providersListBoxFilterAndPaging() {
        PatternsServiceAdapter service = service(fixture());
        JsonObject boxed = service
            .providersList(json("{\"handle\":\"" + NET + "\",\"box\":{\"dim\":0,\"min\":[1,2,3],\"max\":[1,2,3]}}"));
        assertEquals(
            2,
            boxed.getAsJsonArray("providers")
                .size());
        assertEquals(
            0,
            boxed.get("dim")
                .getAsInt());
        assertEquals(
            NODE_A,
            boxed.getAsJsonArray("providers")
                .get(0)
                .getAsJsonArray()
                .get(0)
                .getAsString());
        assertEquals(
            NODE_B,
            boxed.getAsJsonArray("providers")
                .get(1)
                .getAsJsonArray()
                .get(0)
                .getAsString());

        JsonObject otherDim = service
            .providersList(json("{\"handle\":\"" + NET + "\",\"box\":{\"dim\":1,\"min\":[0,0,0],\"max\":[10,10,10]}}"));
        assertEquals(
            0,
            otherDim.getAsJsonArray("providers")
                .size());
        assertFalse(otherDim.has("dim"));

        JsonObject first = service.providersList(json("{\"handle\":\"" + NET + "\",\"limit\":1}"));
        assertEquals(
            1,
            first.getAsJsonArray("providers")
                .size());
        assertEquals(
            0,
            first.get("dim")
                .getAsInt());
        assertEquals(
            "1",
            first.get("nextCursor")
                .getAsString());
        JsonObject second = service.providersList(json("{\"handle\":\"" + NET + "\",\"limit\":1,\"cursor\":\"1\"}"));
        assertEquals(
            NODE_B,
            second.getAsJsonArray("providers")
                .get(0)
                .getAsJsonArray()
                .get(0)
                .getAsString());
        assertEquals(
            "2",
            second.get("nextCursor")
                .getAsString());
        JsonObject third = service.providersList(json("{\"handle\":\"" + NET + "\",\"limit\":1,\"cursor\":\"2\"}"));
        assertEquals(
            NODE_C,
            third.getAsJsonArray("providers")
                .get(0)
                .getAsJsonArray()
                .get(0)
                .getAsString());
        assertFalse(third.has("nextCursor"));
        JsonObject pastEnd = service.providersList(json("{\"handle\":\"" + NET + "\",\"limit\":1,\"cursor\":\"10\"}"));
        assertEquals(
            0,
            pastEnd.getAsJsonArray("providers")
                .size());
        assertFalse(pastEnd.has("dim"));
        assertFalse(pastEnd.has("nextCursor"));
        JsonObject capped = service.providersList(json("{\"handle\":\"" + NET + "\",\"limit\":5000}"));
        assertEquals(
            3,
            capped.getAsJsonArray("providers")
                .size());
    }

    @Test
    public void providersListValidationAndErrors() {
        PatternsServiceAdapter service = service(fixture());
        assertInvalid(service, null, true);
        assertInvalid(service, json("{}"), true);
        assertInvalid(service, json("{\"handle\":\"\"}"), true);
        assertInvalid(service, json("{\"handle\":\"" + NET + "\",\"limit\":0}"), true);
        assertInvalid(service, json("{\"handle\":\"" + NET + "\",\"limit\":-1}"), true);
        assertInvalid(service, json("{\"handle\":\"" + NET + "\",\"cursor\":\"x\"}"), true);
        assertInvalid(service, json("{\"handle\":\"" + NET + "\",\"cursor\":\"\"}"), true);
        assertInvalid(service, json("{\"handle\":\"" + NET + "\",\"box\":{}}"), true);
        assertInvalid(
            service,
            json("{\"handle\":\"" + NET + "\",\"box\":{\"dim\":0,\"min\":[0,0],\"max\":[1,1,1]}}"),
            true);
        assertInvalid(
            service,
            json("{\"handle\":\"" + NET + "\",\"box\":{\"dim\":0,\"min\":[2,0,0],\"max\":[1,1,1]}}"),
            true);
        assertUnknownNetwork(service);
    }

    private static void assertUnknownNetwork(PatternsServiceAdapter service) {
        try {
            service.providersList(json("{\"handle\":\"n-ffffffffffffffff\"}"));
            fail("expected TeaException");
        } catch (TeaException e) {
            assertEquals(ErrorCodes.UNKNOWN_HANDLE, e.code);
        }
    }

    @Test
    public void patternsListDecodesCondensesAndOrdersEntries() {
        PatternsServiceAdapter service = service(fixture());
        JsonObject result = service.patternsList(json("{\"handle\":\"" + NET + "\"}"));
        JsonArray patterns = result.getAsJsonArray("patterns");
        assertEquals(5, patterns.size());
        assertEquals(
            NODE_A,
            patterns.get(0)
                .getAsJsonObject()
                .get("provider")
                .getAsString());
        assertEquals(
            0,
            patterns.get(0)
                .getAsJsonObject()
                .get("slot")
                .getAsInt());
        assertEquals(
            4,
            patterns.get(1)
                .getAsJsonObject()
                .get("slot")
                .getAsInt());
        assertEquals(
            8,
            patterns.get(2)
                .getAsJsonObject()
                .get("slot")
                .getAsInt());
        assertEquals(
            NODE_B,
            patterns.get(3)
                .getAsJsonObject()
                .get("provider")
                .getAsString());
        assertEquals(
            NODE_C,
            patterns.get(4)
                .getAsJsonObject()
                .get("provider")
                .getAsString());

        JsonObject crafting = patterns.get(0)
            .getAsJsonObject();
        assertEquals(
            "crafting",
            crafting.get("type")
                .getAsString());
        assertTrue(
            crafting.get("substitutes")
                .getAsBoolean());
        assertFalse(
            crafting.get("beSubstitute")
                .getAsBoolean());
        assertTrue(
            crafting.get("valid")
                .getAsBoolean());
        JsonArray inputs = crafting.getAsJsonArray("inputs");
        assertEquals(1, inputs.size());
        assertEquals(
            3L,
            inputs.get(0)
                .getAsJsonObject()
                .get("count")
                .getAsLong());
        assertEquals(
            4L,
            crafting.getAsJsonArray("outputs")
                .get(0)
                .getAsJsonObject()
                .get("count")
                .getAsLong());

        JsonObject processing = patterns.get(1)
            .getAsJsonObject();
        assertEquals(
            "processing",
            processing.get("type")
                .getAsString());
        assertTrue(
            processing.get("beSubstitute")
                .getAsBoolean());
        JsonObject water = processing.getAsJsonArray("inputs")
            .get(0)
            .getAsJsonObject();
        assertEquals(
            "fluid",
            water.get("kind")
                .getAsString());
        assertEquals(
            "water",
            water.get("fluid")
                .getAsString());
        assertEquals(
            1000L,
            water.get("amount")
                .getAsLong());

        JsonObject invalid = patterns.get(2)
            .getAsJsonObject();
        assertFalse(
            invalid.get("valid")
                .getAsBoolean());
        assertEquals(
            0,
            invalid.getAsJsonArray("outputs")
                .size());
        assertEquals(
            1,
            invalid.getAsJsonArray("inputs")
                .size());
    }

    @Test
    public void patternsListFiltersProviderBoxAndQuery() {
        PatternsServiceAdapter service = service(fixture());
        JsonObject byProvider = service
            .patternsList(json("{\"handle\":\"" + NET + "\",\"provider\":\"" + NODE_A + "\"}"));
        assertEquals(
            3,
            byProvider.getAsJsonArray("patterns")
                .size());
        assertEquals(
            NODE_A,
            byProvider.getAsJsonArray("patterns")
                .get(0)
                .getAsJsonObject()
                .get("provider")
                .getAsString());

        JsonObject byBox = service
            .patternsList(json("{\"handle\":\"" + NET + "\",\"box\":{\"dim\":0,\"min\":[5,1,1],\"max\":[5,1,1]}}"));
        assertEquals(
            1,
            byBox.getAsJsonArray("patterns")
                .size());
        assertEquals(
            NODE_C,
            byBox.getAsJsonArray("patterns")
                .get(0)
                .getAsJsonObject()
                .get("provider")
                .getAsString());

        JsonObject providerAndEmptyBox = service.patternsList(
            json(
                "{\"handle\":\"" + NET
                    + "\",\"provider\":\""
                    + NODE_A
                    + "\",\"box\":{\"dim\":0,\"min\":[5,1,1],\"max\":[5,1,1]}}"));
        assertEquals(
            0,
            providerAndEmptyBox.getAsJsonArray("patterns")
                .size());

        JsonObject iron = service.patternsList(json("{\"handle\":\"" + NET + "\",\"query\":\"IRON\"}"));
        assertEquals(
            1,
            iron.getAsJsonArray("patterns")
                .size());
        assertEquals(
            0,
            iron.getAsJsonArray("patterns")
                .get(0)
                .getAsJsonObject()
                .get("slot")
                .getAsInt());

        JsonObject water = service.patternsList(json("{\"handle\":\"" + NET + "\",\"query\":\"wat\"}"));
        assertEquals(
            1,
            water.getAsJsonArray("patterns")
                .size());
        assertEquals(
            4,
            water.getAsJsonArray("patterns")
                .get(0)
                .getAsJsonObject()
                .get("slot")
                .getAsInt());

        JsonObject coal = service.patternsList(json("{\"handle\":\"" + NET + "\",\"query\":\"COAL\"}"));
        assertEquals(
            2,
            coal.getAsJsonArray("patterns")
                .size());
        assertEquals(
            8,
            coal.getAsJsonArray("patterns")
                .get(0)
                .getAsJsonObject()
                .get("slot")
                .getAsInt());
        assertEquals(
            NODE_B,
            coal.getAsJsonArray("patterns")
                .get(1)
                .getAsJsonObject()
                .get("provider")
                .getAsString());

        JsonObject diamond = service.patternsList(json("{\"handle\":\"" + NET + "\",\"query\":\"diamond\"}"));
        assertEquals(
            2,
            diamond.getAsJsonArray("patterns")
                .size());
        JsonObject none = service.patternsList(json("{\"handle\":\"" + NET + "\",\"query\":\"nothing\"}"));
        assertEquals(
            0,
            none.getAsJsonArray("patterns")
                .size());
    }

    @Test
    public void patternsListPaging() {
        PatternsServiceAdapter service = service(fixture());
        JsonObject first = service.patternsList(json("{\"handle\":\"" + NET + "\",\"limit\":2}"));
        assertEquals(
            2,
            first.getAsJsonArray("patterns")
                .size());
        assertEquals(
            "2",
            first.get("nextCursor")
                .getAsString());
        JsonObject second = service.patternsList(json("{\"handle\":\"" + NET + "\",\"limit\":2,\"cursor\":\"2\"}"));
        assertEquals(
            2,
            second.getAsJsonArray("patterns")
                .size());
        assertEquals(
            "4",
            second.get("nextCursor")
                .getAsString());
        JsonObject third = service.patternsList(json("{\"handle\":\"" + NET + "\",\"limit\":2,\"cursor\":\"4\"}"));
        assertEquals(
            1,
            third.getAsJsonArray("patterns")
                .size());
        assertFalse(third.has("nextCursor"));
        JsonObject past = service.patternsList(json("{\"handle\":\"" + NET + "\",\"limit\":2,\"cursor\":\"10\"}"));
        assertEquals(
            0,
            past.getAsJsonArray("patterns")
                .size());
        assertFalse(past.has("nextCursor"));
    }

    @Test
    public void patternsListValidationAndErrors() {
        PatternsServiceAdapter service = service(fixture());
        assertInvalid(service, null, false);
        assertInvalid(service, json("{}"), false);
        assertInvalid(service, json("{\"handle\":\"\"}"), false);
        assertInvalid(service, json("{\"handle\":\"" + NET + "\",\"provider\":\"\"}"), false);
        assertInvalid(service, json("{\"handle\":\"" + NET + "\",\"query\":5}"), false);
        assertInvalid(service, json("{\"handle\":\"" + NET + "\",\"limit\":0}"), false);
        assertInvalid(service, json("{\"handle\":\"" + NET + "\",\"cursor\":\"x\"}"), false);
        assertInvalid(service, json("{\"handle\":\"" + NET + "\",\"box\":{\"dim\":0}}"), false);

        try {
            service.patternsList(json("{\"handle\":\"" + NET + "\",\"provider\":\"p-1234567890abcdef\"}"));
            fail("expected TeaException");
        } catch (TeaException e) {
            assertEquals(ErrorCodes.UNKNOWN_HANDLE, e.code);
        }
        try {
            service.patternsList(json("{\"handle\":\"" + NET + "\",\"provider\":\"" + NODE_OTHER + "\"}"));
            fail("expected TeaException");
        } catch (TeaException e) {
            assertEquals(ErrorCodes.UNKNOWN_HANDLE, e.code);
        }
        try {
            service.patternsList(json("{\"handle\":\"" + NET + "\",\"provider\":\"" + NODE_NON_PROVIDER + "\"}"));
            fail("expected TeaException");
        } catch (TeaException e) {
            assertEquals(ErrorCodes.UNSUPPORTED, e.code);
        }
        try {
            service.patternsList(json("{\"handle\":\"n-ffffffffffffffff\"}"));
            fail("expected TeaException");
        } catch (TeaException e) {
            assertEquals(ErrorCodes.UNKNOWN_HANDLE, e.code);
        }
    }

    private static void assertInvalid(PatternsServiceAdapter service, JsonObject params, boolean providers) {
        try {
            if (providers) {
                service.providersList(params);
            } else {
                service.patternsList(params);
            }
            fail("expected RpcException");
        } catch (RpcException e) {
            assertEquals(-32602, e.code);
        }
    }
}
