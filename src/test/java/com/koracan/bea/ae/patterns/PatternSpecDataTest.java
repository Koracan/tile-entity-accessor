package com.koracan.bea.ae.patterns;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import org.junit.Test;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.koracan.bea.rpc.RpcException;

public class PatternSpecDataTest {

    private static JsonObject json(String text) {
        return new JsonParser().parse(text)
            .getAsJsonObject();
    }

    private static PatternSpecData parseValid(String text) {
        return PatternSpecData.parse(json(text));
    }

    @Test
    public void parsesValidCraftingSpec() {
        PatternSpecData spec = parseValid(
            "{\"type\":\"crafting\",\"inputs\":[{\"item\":\"minecraft:planks\",\"meta\":1},null,null,null,null,null,null,null,null],"
                + "\"outputs\":[{\"item\":\"minecraft:stick\",\"count\":4}],"
                + "\"substitutes\":true,\"beSubstitute\":true,\"author\":\"bot\",\"encodedAt\":1234}");
        assertEquals("crafting", spec.type);
        assertTrue(spec.isCrafting());
        assertEquals(9, spec.inputs.size());
        assertEquals(
            "minecraft:planks",
            spec.inputs.get(0)
                .get("item")
                .getAsString());
        for (int i = 1; i < 9; i++) assertNull(spec.inputs.get(i));
        assertEquals(1, spec.outputs.size());
        assertTrue(spec.substitutes);
        assertTrue(spec.beSubstitute);
        assertEquals("bot", spec.author);
        assertEquals(Long.valueOf(1234L), spec.encodedAt);

        PatternSpecData minimal = parseValid(
            "{\"type\":\"crafting\",\"inputs\":[{\"kind\":\"item\",\"item\":\"minecraft:log\"},null,null,null,null,null,null,null,null]}");
        assertNull(minimal.outputs);
        assertFalse(minimal.substitutes);
        assertFalse(minimal.beSubstitute);
        assertNull(minimal.author);
        assertNull(minimal.encodedAt);
    }

    @Test
    public void parsesValidProcessingSpecWithFluidsAndNbt() {
        PatternSpecData spec = parseValid(
            "{\"type\":\"processing\",\"inputs\":[{\"item\":\"minecraft:coal\",\"nbt\":{\"type\":\"compound\",\"value\":{\"x\":{\"type\":\"int\",\"value\":1}}}},"
                + "{\"kind\":\"fluid\",\"fluid\":\"water\",\"amount\":1000}],"
                + "\"outputs\":[{\"fluid\":\"lava\",\"amount\":50},{\"item\":\"minecraft:diamond\"}]}");
        assertEquals("processing", spec.type);
        assertFalse(spec.isCrafting());
        assertEquals(2, spec.inputs.size());
        assertEquals(2, spec.outputs.size());
        assertEquals(
            "water",
            spec.inputs.get(1)
                .get("fluid")
                .getAsString());
        assertEquals(
            "lava",
            spec.outputs.get(0)
                .get("fluid")
                .getAsString());
    }

    @Test
    public void rejectsInvalidCraftingSpecs() {
        assertInvalid(null);
        assertInvalid(json("{}"));
        assertInvalid(json("{\"type\":\"bogus\",\"inputs\":[]}"));
        assertInvalid(json("{\"type\":\"crafting\"}"));
        assertInvalid(json("{\"type\":\"crafting\",\"inputs\":null}"));
        assertInvalid(json("{\"type\":\"crafting\",\"inputs\":{}}"));
        assertInvalid(json("{\"type\":\"crafting\",\"inputs\":[null,null,null,null,null,null,null,null]}"));
        assertInvalid(json("{\"type\":\"crafting\",\"inputs\":[null,null,null,null,null,null,null,null,5]}"));
        assertInvalid(
            json("{\"type\":\"crafting\",\"inputs\":[{\"fluid\":\"water\"},null,null,null,null,null,null,null,null]}"));
        assertInvalid(
            json(
                "{\"type\":\"crafting\",\"inputs\":[{\"kind\":\"fluid\",\"fluid\":\"water\"},null,null,null,null,null,null,null,null]}"));
        assertInvalid(
            json(
                "{\"type\":\"crafting\",\"inputs\":[{\"kind\":\"item\",\"item\":\"minecraft:log\"},null,null,null,null,null,null,null,null],\"outputs\":[]}"));
        assertInvalid(
            json(
                "{\"type\":\"crafting\",\"inputs\":[{\"kind\":\"item\",\"item\":\"minecraft:log\"},null,null,null,null,null,null,null,null],\"outputs\":[{\"fluid\":\"water\"}]}"));
        assertInvalid(
            json(
                "{\"type\":\"crafting\",\"inputs\":[{\"kind\":\"item\",\"item\":\"minecraft:log\"},null,null,null,null,null,null,null,null],\"outputs\":{}}"));
    }

    @Test
    public void rejectsInvalidProcessingSpecs() {
        assertInvalid(json("{\"type\":\"processing\",\"inputs\":[],\"outputs\":[{\"item\":\"a\"}]}"));
        assertInvalid(
            json(
                "{\"type\":\"processing\",\"inputs\":[{\"item\":\"a\"},{\"item\":\"a\"},{\"item\":\"a\"},{\"item\":\"a\"},{\"item\":\"a\"},{\"item\":\"a\"},{\"item\":\"a\"},{\"item\":\"a\"},{\"item\":\"a\"},{\"item\":\"a\"}],\"outputs\":[{\"item\":\"b\"}]}"));
        assertInvalid(json("{\"type\":\"processing\",\"inputs\":[null],\"outputs\":[{\"item\":\"b\"}]}"));
        assertInvalid(json("{\"type\":\"processing\",\"inputs\":[{\"item\":\"a\"}]}"));
        assertInvalid(json("{\"type\":\"processing\",\"inputs\":[{\"item\":\"a\"}],\"outputs\":[]}"));
        assertInvalid(
            json(
                "{\"type\":\"processing\",\"inputs\":[{\"item\":\"a\"}],\"outputs\":[{\"item\":\"b\"},{\"item\":\"b\"},{\"item\":\"b\"},{\"item\":\"b\"},{\"item\":\"b\"},{\"item\":\"b\"},{\"item\":\"b\"},{\"item\":\"b\"},{\"item\":\"b\"},{\"item\":\"b\"}]}"));
        assertInvalid(json("{\"type\":\"processing\",\"inputs\":[{\"item\":\"a\"}],\"outputs\":{}}"));
    }

    @Test
    public void rejectsInvalidFieldsAndResourceSpecs() {
        String validInput = "\"inputs\":[{\"item\":\"a\"}],\"outputs\":[{\"item\":\"b\"}]";
        assertInvalid(json("{\"type\":\"processing\",\"inputs\":[{}],\"outputs\":[{\"item\":\"b\"}]}"));
        assertInvalid(
            json(
                "{\"type\":\"processing\",\"inputs\":[{\"item\":\"a\",\"fluid\":\"water\"}],\"outputs\":[{\"item\":\"b\"}]}"));
        assertInvalid(
            json(
                "{\"type\":\"processing\",\"inputs\":[{\"kind\":\"bogus\",\"item\":\"a\"}],\"outputs\":[{\"item\":\"b\"}]}"));
        assertInvalid(json("{\"type\":\"processing\",\"inputs\":[{\"item\":\"\"}],\"outputs\":[{\"item\":\"b\"}]}"));
        assertInvalid(
            json("{\"type\":\"processing\",\"inputs\":[{\"item\":\"a\",\"meta\":-1}],\"outputs\":[{\"item\":\"b\"}]}"));
        assertInvalid(
            json(
                "{\"type\":\"processing\",\"inputs\":[{\"item\":\"a\",\"meta\":\"x\"}],\"outputs\":[{\"item\":\"b\"}]}"));
        assertInvalid(
            json("{\"type\":\"processing\",\"inputs\":[{\"item\":\"a\",\"count\":0}],\"outputs\":[{\"item\":\"b\"}]}"));
        assertInvalid(
            json(
                "{\"type\":\"processing\",\"inputs\":[{\"item\":\"a\",\"nbt\":\"x\"}],\"outputs\":[{\"item\":\"b\"}]}"));
        assertInvalid(
            json(
                "{\"type\":\"processing\",\"inputs\":[{\"item\":\"a\",\"nbt\":{\"type\":\"bogus\",\"value\":1}}],\"outputs\":[{\"item\":\"b\"}]}"));
        assertInvalid(
            json(
                "{\"type\":\"processing\",\"inputs\":[{\"item\":\"a\",\"nbtDigest\":\"abc\"}],\"outputs\":[{\"item\":\"b\"}]}"));
        assertInvalid(
            json(
                "{\"type\":\"processing\",\"inputs\":[{\"item\":\"a\",\"nbtDigest\":5}],\"outputs\":[{\"item\":\"b\"}]}"));
        assertInvalid(
            json(
                "{\"type\":\"processing\",\"inputs\":[{\"fluid\":\"water\",\"amount\":0}],\"outputs\":[{\"item\":\"b\"}]}"));
        assertInvalid(
            json(
                "{\"type\":\"processing\",\"inputs\":[{\"fluid\":\"water\",\"count\":-1}],\"outputs\":[{\"item\":\"b\"}]}"));
        assertInvalid(json("{\"type\":\"processing\"," + validInput + ",\"substitutes\":\"yes\"}"));
        assertInvalid(json("{\"type\":\"processing\"," + validInput + ",\"beSubstitute\":1}"));
        assertInvalid(json("{\"type\":\"processing\"," + validInput + ",\"author\":5}"));
        assertInvalid(json("{\"type\":\"processing\"," + validInput + ",\"encodedAt\":-1}"));
        assertInvalid(json("{\"type\":\"processing\"," + validInput + ",\"encodedAt\":\"x\"}"));

        PatternSpecData withEmptyDigest = PatternSpecData.parse(
            json(
                "{\"type\":\"processing\",\"inputs\":[{\"item\":\"a\",\"nbtDigest\":\"\"}],\"outputs\":[{\"fluid\":\"water\"}]}"));
        assertEquals(1, withEmptyDigest.inputs.size());
        assertEquals(
            "water",
            withEmptyDigest.outputs.get(0)
                .get("fluid")
                .getAsString());
    }

    private static void assertInvalid(JsonObject spec) {
        try {
            PatternSpecData.parse(spec);
            fail("expected RpcException");
        } catch (RpcException e) {
            assertEquals(-32602, e.code);
        }
    }
}
