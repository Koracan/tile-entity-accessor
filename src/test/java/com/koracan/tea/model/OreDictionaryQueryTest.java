package com.koracan.tea.model;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import java.util.Arrays;
import java.util.Collections;

import org.junit.Test;

import com.google.gson.JsonArray;
import com.koracan.tea.ae.AeResourceViews;
import com.koracan.tea.ae.AeStoredResource;
import com.koracan.tea.ae.patterns.PatternViewData;
import com.koracan.tea.rpc.RpcException;

public class OreDictionaryQueryTest {

    private static final ItemStackData IRON = new ItemStackData("minecraft:iron_ingot", 0, 1, "Iron Ingot", null, "");
    private static final ItemStackData ALT_IRON = new ItemStackData("mod:iron_ingot_alt", 0, 1, "Alt Iron", null, "");
    private static final ItemStackData COAL = new ItemStackData("minecraft:coal", 0, 1, "Coal", null, "");

    private final FakeOreDictionary ores = new FakeOreDictionary().register("ingotIron", "minecraft:iron_ingot", 0)
        .register("ingotIron", "mod:iron_ingot_alt", 0)
        .register("plankWood", "minecraft:planks", -1);
    private final ItemLookup lookup = new ItemLookup(ItemNameIndex.empty(), ores, ItemRegistryLookup.NONE);

    @Test
    public void itemQueryMatchesOreNamesCaseInsensitivelyAndMembersByItemMeta() {
        assertTrue(lookup.matches(IRON, "ingotIron"));
        assertTrue(lookup.matches(IRON, "INGOTIRON"));
        assertFalse(lookup.matches(COAL, "ingotIron"));
        assertTrue(lookup.matches(new ItemStackData("minecraft:planks", 3, 1, "", null, ""), "plankWood"));
        assertFalse(lookup.matches(IRON, "ingotGold"));
        assertEquals("ingotIron", lookup.canonicalOreName("ingotiron"));

        ItemStackData planksWildcard = new ItemStackData("minecraft:planks", -1, 1, "", null, "");
        assertEquals("plankWood", lookup.findOreName(Collections.singletonList(planksWildcard)));
    }

    @Test
    public void lookupResolvesByOreNameAndReportsAmbiguity() {
        ItemStackData unique = lookup.resolveKnownItem("ingotIron", Arrays.asList(IRON, COAL));
        assertEquals("minecraft:iron_ingot", unique.item.registryName());
        try {
            lookup.resolveKnownItem("ingotIron", Arrays.asList(IRON, ALT_IRON));
            fail("expected ambiguous ore query");
        } catch (RpcException e) {
            assertEquals(ErrorCodes.AMBIGUOUS, e.code);
            assertTrue(e.data instanceof JsonArray);
            assertEquals(2, ((JsonArray) e.data).size());
        }
        try {
            lookup.resolveKnownItem("ingotGold", Arrays.asList(IRON, COAL));
            fail("expected not found ore query");
        } catch (RpcException e) {
            assertEquals(ErrorCodes.NOT_FOUND, e.code);
        }
    }

    @Test
    public void aeStorageAndPatternQueriesMatchOreNames() {
        assertTrue(AeResourceViews.matchesItemQuery(IRON, "ingotIron", lookup));
        assertFalse(AeResourceViews.matchesItemQuery(COAL, "ingotIron", lookup));

        PatternViewData view = new PatternViewData(
            "processing",
            Collections.singletonList(AeStoredResource.item(IRON, 1L, false)),
            Collections.singletonList(AeStoredResource.item(COAL, 1L, false)),
            false,
            false,
            true);
        assertTrue(view.matchesQuery("ingotIron", lookup));
        assertTrue(view.matchesQuery("INGOTIRON", lookup));
        assertFalse(view.matchesQuery("ingotGold", lookup));
    }
}
