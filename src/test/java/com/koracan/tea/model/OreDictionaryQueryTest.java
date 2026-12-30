package com.koracan.tea.model;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import java.util.Arrays;
import java.util.Collections;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import com.google.gson.JsonArray;
import com.koracan.tea.ae.AeResourceViews;
import com.koracan.tea.ae.AeStoredResource;
import com.koracan.tea.ae.patterns.PatternViewData;
import com.koracan.tea.craft.ItemResolver;
import com.koracan.tea.rpc.RpcException;

public class OreDictionaryQueryTest {

    private static final ItemStackData IRON = new ItemStackData("minecraft:iron_ingot", 0, 1, "Iron Ingot", null, "");
    private static final ItemStackData ALT_IRON = new ItemStackData("mod:iron_ingot_alt", 0, 1, "Alt Iron", null, "");
    private static final ItemStackData COAL = new ItemStackData("minecraft:coal", 0, 1, "Coal", null, "");

    @Before
    public void setUp() {
        FakeOreDictionary ores = new FakeOreDictionary().register("ingotIron", "minecraft:iron_ingot", 0)
            .register("ingotIron", "mod:iron_ingot_alt", 0)
            .register("plankWood", "minecraft:planks", -1);
        OreDictionaryLookup.install(ores);
    }

    @After
    public void tearDown() {
        OreDictionaryLookup.install(null);
    }

    @Test
    public void itemQueryMatchesOreNamesCaseInsensitivelyAndMembersByItemMeta() {
        assertTrue(ItemQuery.matches(IRON, "ingotIron"));
        assertTrue(ItemQuery.matches(IRON, "INGOTIRON"));
        assertFalse(ItemQuery.matches(COAL, "ingotIron"));
        assertTrue(ItemQuery.matches(new ItemStackData("minecraft:planks", 3, 1, "", null, ""), "plankWood"));
        assertFalse(ItemQuery.matches(IRON, "ingotGold"));
        assertEquals(
            "ingotIron",
            OreDictionaryLookup.current()
                .canonicalOreName("ingotiron"));

        ItemStackData planksWildcard = new ItemStackData("minecraft:planks", -1, 1, "", null, "");
        assertEquals(
            "plankWood",
            OreDictionaryLookup.current()
                .findOreName(Collections.singletonList(planksWildcard)));
    }

    @Test
    public void itemResolverMatchesByOreNameAndReportsAmbiguity() {
        ItemStackData unique = ItemResolver.resolve("ingotIron", Arrays.asList(IRON, COAL));
        assertEquals("minecraft:iron_ingot", unique.item);
        try {
            ItemResolver.resolve("ingotIron", Arrays.asList(IRON, ALT_IRON));
            fail("expected ambiguous ore query");
        } catch (RpcException e) {
            assertEquals(ErrorCodes.AMBIGUOUS, e.code);
            assertTrue(e.data instanceof JsonArray);
            assertEquals(2, ((JsonArray) e.data).size());
        }
        try {
            ItemResolver.resolve("ingotGold", Arrays.asList(IRON, COAL));
            fail("expected not found ore query");
        } catch (RpcException e) {
            assertEquals(ErrorCodes.NOT_FOUND, e.code);
        }
    }

    @Test
    public void aeStorageAndPatternQueriesMatchOreNames() {
        assertTrue(AeResourceViews.matchesItemQuery(IRON, "ingotIron"));
        assertFalse(AeResourceViews.matchesItemQuery(COAL, "ingotIron"));

        PatternViewData view = new PatternViewData(
            "processing",
            Collections.singletonList(AeStoredResource.item(IRON, 1L, false)),
            Collections.singletonList(AeStoredResource.item(COAL, 1L, false)),
            false,
            false,
            true);
        assertTrue(view.matchesQuery("ingotIron"));
        assertTrue(view.matchesQuery("INGOTIRON"));
        assertFalse(view.matchesQuery("ingotGold"));
    }
}
