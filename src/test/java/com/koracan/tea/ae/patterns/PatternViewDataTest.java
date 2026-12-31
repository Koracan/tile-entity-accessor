package com.koracan.tea.ae.patterns;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import org.junit.Test;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.koracan.tea.ae.AeStoredResource;
import com.koracan.tea.model.FluidStackData;
import com.koracan.tea.model.ItemLookup;
import com.koracan.tea.model.ItemStackData;

public class PatternViewDataTest {

    private static AeStoredResource item(String id, int meta, String display, String digest, long count) {
        return AeStoredResource.item(new ItemStackData(id, meta, 1, display, null, digest), count, false);
    }

    private static AeStoredResource fluid(String id, String display, long amount) {
        return AeStoredResource.fluid(new FluidStackData(id, 1, display), amount, false);
    }

    @Test
    public void condensationSumsDuplicateResourcesPreservingOrder() {
        List<AeStoredResource> raw = new ArrayList<AeStoredResource>();
        raw.add(item("minecraft:iron_ingot", 0, "Iron Ingot", "", 2L));
        raw.add(null);
        raw.add(fluid("water", "Water", 1000L));
        raw.add(item("minecraft:iron_ingot", 0, "Iron Ingot", "", 3L));
        raw.add(item("minecraft:iron_ingot", 0, "Iron Ingot", "abc", 1L));
        raw.add(fluid("water", "Water", 500L));
        raw.add(item("minecraft:coal", 0, "Coal", "", 0L));

        List<AeStoredResource> condensed = PatternViewData.condense(raw);
        assertEquals(3, condensed.size());
        assertEquals("minecraft:iron_ingot", condensed.get(0).item.item.registryName());
        assertEquals(5L, condensed.get(0).count);
        assertEquals("water", condensed.get(1).fluid.fluid);
        assertEquals(1500L, condensed.get(1).count);
        assertEquals("abc", condensed.get(2).item.nbtDigest);
        assertEquals(1L, condensed.get(2).count);
        assertTrue(
            PatternViewData.condense(null)
                .isEmpty());
    }

    @Test
    public void queryMatchesInputsAndOutputsByContainedNameOrDisplay() {
        PatternViewData view = new PatternViewData(
            "processing",
            Arrays.asList(item("minecraft:iron_ingot", 0, "Iron Ingot", "", 1L)),
            Arrays.asList(fluid("water", "Water", 1000L)),
            true,
            false,
            true);
        assertTrue(view.matchesQuery(null, ItemLookup.empty()));
        assertTrue(view.matchesQuery("", ItemLookup.empty()));
        assertTrue(view.matchesQuery("iron", ItemLookup.empty()));
        assertTrue(view.matchesQuery("INGOT", ItemLookup.empty()));
        assertTrue(view.matchesQuery("minecraft:iron_ingot@0", ItemLookup.empty()));
        assertTrue(view.matchesQuery("water", ItemLookup.empty()));
        assertTrue(view.matchesQuery("WAT", ItemLookup.empty()));
        assertFalse(view.matchesQuery("lava", ItemLookup.empty()));

        PatternViewData empty = new PatternViewData("crafting", null, null, false, false, false);
        assertTrue(empty.matchesQuery("", ItemLookup.empty()));
        assertFalse(empty.matchesQuery("iron", ItemLookup.empty()));
    }

    @Test
    public void jsonShapeCarriesFlagsAndGenericResourceStacks() {
        PatternViewData view = new PatternViewData(
            "crafting",
            Arrays.asList(item("minecraft:planks", 1, "Spruce Planks", "", 1L)),
            Arrays.asList(item("minecraft:stick", 0, "Stick", "", 4L)),
            true,
            true,
            true);
        JsonObject withPrefix = PatternViews.patternJson(view, "p-1", Integer.valueOf(3), ItemLookup.empty());
        assertEquals(
            "p-1",
            withPrefix.get("provider")
                .getAsString());
        assertEquals(
            3,
            withPrefix.get("slot")
                .getAsInt());
        assertEquals(
            "crafting",
            withPrefix.get("type")
                .getAsString());
        assertTrue(
            withPrefix.get("substitutes")
                .getAsBoolean());
        assertTrue(
            withPrefix.get("beSubstitute")
                .getAsBoolean());
        assertTrue(
            withPrefix.get("valid")
                .getAsBoolean());
        assertFalse(withPrefix.has("craftable"));

        JsonObject input = withPrefix.getAsJsonArray("inputs")
            .get(0)
            .getAsJsonObject();
        assertEquals(
            "item",
            input.get("kind")
                .getAsString());
        assertEquals(
            "minecraft:planks",
            input.get("item")
                .getAsString());
        assertEquals(
            1,
            input.get("meta")
                .getAsInt());
        assertEquals(
            1L,
            input.get("count")
                .getAsLong());
        assertEquals(
            "Spruce Planks",
            input.get("display")
                .getAsString());
        JsonObject output = withPrefix.getAsJsonArray("outputs")
            .get(0)
            .getAsJsonObject();
        assertEquals(
            4L,
            output.get("count")
                .getAsLong());

        PatternViewData fluidView = new PatternViewData(
            "processing",
            Arrays.asList(fluid("lava", "Lava", 250L)),
            Arrays.asList(fluid("water", "Water", 1000L)),
            false,
            false,
            true);
        JsonObject plain = PatternViews.patternJson(fluidView, null, null, ItemLookup.empty());
        assertFalse(plain.has("provider"));
        assertFalse(plain.has("slot"));
        JsonArray inputs = plain.getAsJsonArray("inputs");
        JsonObject lava = inputs.get(0)
            .getAsJsonObject();
        assertEquals(
            "fluid",
            lava.get("kind")
                .getAsString());
        assertEquals(
            "lava",
            lava.get("fluid")
                .getAsString());
        assertEquals(
            250L,
            lava.get("amount")
                .getAsLong());

        PatternViewData invalid = PatternViewData.invalid();
        JsonObject invalidJson = PatternViews.patternJson(invalid, null, null, ItemLookup.empty());
        assertEquals(
            "processing",
            invalidJson.get("type")
                .getAsString());
        assertFalse(
            invalidJson.get("valid")
                .getAsBoolean());
        assertEquals(
            0,
            invalidJson.getAsJsonArray("inputs")
                .size());
        assertEquals(
            0,
            invalidJson.getAsJsonArray("outputs")
                .size());
    }
}
