package com.koracan.tea.rpc;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import java.util.Arrays;
import java.util.List;

import org.junit.Test;

import com.google.gson.JsonParser;
import com.koracan.tea.model.ErrorCodes;

public class ParamsTest {

    private enum Mode {
        FAST,
        SLOW
    }

    @Test
    public void missingAndWrongTypedValuesReportPath() {
        assertInvalid("missing required parameter 'query'", () -> params("{}").requireNonEmptyString("query"));
        assertInvalid(
            "missing required parameter 'box.dim'",
            () -> params("{\"box\":{}}").requireObject("box")
                .requireInt("dim"));
        assertInvalid("parameter 'limit' must be an integer", () -> params("{\"limit\":1.5}").requireInt("limit"));
        assertInvalid("parameter 'limit' must be an integer", () -> params("{\"limit\":\"3\"}").requireInt("limit"));
        assertInvalid("parameter 'flag' must be a boolean", () -> params("{\"flag\":\"true\"}").requireBoolean("flag"));
        assertInvalid("parameter 'name' must be a string", () -> params("{\"name\":3}").requireString("name"));
        assertInvalid(
            "parameter 'text' must not be empty",
            () -> params("{\"text\":\"\"}").requireNonEmptyString("text"));
    }

    @Test
    public void collectionsValidateElementsWithElementPaths() {
        assertInvalid(
            "parameter 'box.min' must be an array of 3 integers",
            () -> params("{\"box\":{\"min\":[1,2]}}").requireObject("box")
                .requireIntArray("min", 3));
        assertInvalid(
            "parameter 'ids[1]' must be a string",
            () -> params("{\"ids\":[\"a\",2]}").requireStringList("ids"));
        assertInvalid(
            "parameter 'items[0].name' must be a string",
            () -> params("{\"items\":[{\"name\":2}]}").requireObjectList("items")
                .get(0)
                .requireString("name"));
        int[] min = params("{\"box\":{\"min\":[1,2,3]}}").requireObject("box")
            .requireIntArray("min", 3);
        assertArrayEquals(new int[] { 1, 2, 3 }, min);
        List<String> ids = params("{\"ids\":[\"a\",\"b\"]}").requireStringList("ids");
        assertEquals(Arrays.asList("a", "b"), ids);
        assertEquals(
            Arrays.asList(Integer.valueOf(1), Integer.valueOf(2)),
            params("{\"nums\":[1,2]}").requireIntList("nums"));
        assertEquals(
            "b",
            params("{\"items\":[{\"name\":\"a\"},{\"name\":\"b\"}]}").requireObjectList("items")
                .get(1)
                .requireString("name"));
    }

    @Test
    public void choicesEnumsAndNumberOrMax() {
        assertEquals("item", params("{\"kind\":\"item\"}").optionalChoice("kind", "all", "item", "fluid"));
        assertEquals("all", params("{}").optionalChoice("kind", "all", "item", "fluid"));
        assertInvalid(
            "parameter 'kind' must be one of",
            () -> params("{\"kind\":\"bogus\"}").requireChoice("kind", "item", "fluid"));
        assertEquals(Mode.SLOW, params("{\"mode\":\"SLOW\"}").requireEnum("mode", Mode.class));
        assertEquals(Mode.FAST, params("{}").optionalEnum("mode", Mode.FAST));
        assertInvalid(
            "parameter 'mode' must be one of",
            () -> params("{\"mode\":\"BOGUS\"}").requireEnum("mode", Mode.class));
        assertEquals(Long.MAX_VALUE, params("{\"count\":\"max\"}").optionalNumberOrMax("count", Long.MAX_VALUE));
        assertEquals(12L, params("{\"count\":12}").optionalNumberOrMax("count", 7L, Long.MAX_VALUE));
        assertEquals(7L, params("{}").optionalNumberOrMax("count", 7L, Long.MAX_VALUE));
        assertInvalid(
            "parameter 'count' must be a positive integer or \"max\"",
            () -> params("{\"count\":0}").requireNumberOrMax("count", 9L));
        assertInvalid(
            "parameter 'count' must be a positive integer or \"max\"",
            () -> params("{\"count\":\"all\"}").requireNumberOrMax("count", 9L));
        assertInvalid(
            "parameter 'count' must be a positive integer or \"max\"",
            () -> params("{\"count\":true}").requireNumberOrMax("count", 9L));
    }

    @Test
    public void rawAccessAndNullValues() {
        Params params = params("{\"spec\":{\"type\":\"crafting\"},\"absent\":null}");
        assertTrue(
            params.raw()
                .has("spec"));
        assertTrue(
            params.requireElement("spec")
                .isJsonObject());
        assertEquals(
            "crafting",
            params.requireObject("spec")
                .requireString("type"));
        assertFalse(params.has("absent"));
        assertEquals("fallback", params.optionalString("absent", "fallback"));
    }

    private static Params params(String json) {
        return Params.of(
            new JsonParser().parse(json)
                .getAsJsonObject());
    }

    private static void assertInvalid(String messagePart, Runnable action) {
        try {
            action.run();
            fail("expected RpcException for " + messagePart);
        } catch (RpcException ex) {
            assertEquals(ErrorCodes.INVALID_PARAMS, ex.code);
            assertTrue(
                ex.getMessage(),
                ex.getMessage()
                    .contains(messagePart));
        }
    }
}
