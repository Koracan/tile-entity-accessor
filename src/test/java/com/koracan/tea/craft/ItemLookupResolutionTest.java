package com.koracan.tea.craft;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import java.util.Arrays;
import java.util.List;

import org.junit.Test;

import com.google.gson.JsonArray;
import com.koracan.tea.model.ErrorCodes;
import com.koracan.tea.model.ItemLookup;
import com.koracan.tea.model.ItemNameIndex;
import com.koracan.tea.model.ItemRegistryLookup;
import com.koracan.tea.model.ItemStackData;
import com.koracan.tea.model.OreDictionaryLookup;
import com.koracan.tea.rpc.RpcException;

public class ItemLookupResolutionTest {

    private static final ItemStackData OAK = new ItemStackData("minecraft:planks", 0, 1, "Oak Wood Planks", null, "");
    private static final ItemStackData BIRCH = new ItemStackData(
        "minecraft:planks",
        1,
        1,
        "Birch Wood Planks",
        null,
        "");
    private static final ItemStackData STICK = new ItemStackData("minecraft:stick", 0, 1, "Stick", null, "");
    private static final List<ItemStackData> KNOWN = Arrays.asList(OAK, BIRCH, STICK);

    private static ItemLookup lookup() {
        return new ItemLookup(ItemNameIndex.empty(), OreDictionaryLookup.NONE, ItemRegistryLookup.NONE);
    }

    @Test
    public void resolvesByRegistryNameMetaAndDisplay() {
        ItemLookup lookup = lookup();
        assertEquals("minecraft:stick", lookup.resolveKnownItem("minecraft:stick", KNOWN).item.registryName());
        assertEquals(1, lookup.resolveKnownItem("minecraft:stick", KNOWN).count);
        ItemStackData birch = lookup.resolveKnownItem("minecraft:planks@1", KNOWN);
        assertEquals(1, birch.meta);
        ItemStackData byDisplay = lookup.resolveKnownItem("Birch Wood Planks", KNOWN);
        assertEquals(1, byDisplay.meta);
        assertEquals("minecraft:stick", lookup.resolveKnownItem("Stick", KNOWN).item.registryName());
    }

    @Test
    public void ambiguousQueryThrowsWithDataList() {
        ItemLookup lookup = lookup();
        try {
            lookup.resolveKnownItem("minecraft:planks", KNOWN);
            fail("expected ambiguous");
        } catch (RpcException e) {
            assertEquals(ErrorCodes.AMBIGUOUS, e.code);
            assertTrue(e.data instanceof JsonArray);
            assertEquals(2, ((JsonArray) e.data).size());
        }
        try {
            lookup.resolveKnownItem("planks", KNOWN);
            fail("expected ambiguous display query");
        } catch (RpcException e) {
            assertEquals(ErrorCodes.AMBIGUOUS, e.code);
        }
    }

    @Test
    public void unknownQueryThrowsNotFound() {
        ItemLookup lookup = lookup();
        try {
            lookup.resolveKnownItem("minecraft:diamond", KNOWN);
            fail("expected not found");
        } catch (RpcException e) {
            assertEquals(ErrorCodes.NOT_FOUND, e.code);
        }
        try {
            lookup.resolveKnownItem("", KNOWN);
            fail("expected not found for empty query");
        } catch (RpcException e) {
            assertEquals(ErrorCodes.NOT_FOUND, e.code);
        }
    }

    @Test
    public void recipeCatalogDefaultResolveUsesKnownItems() {
        ItemLookup lookup = lookup();
        RecipeCatalog catalog = new Fakes.TestCatalog(lookup);
        try {
            catalog.resolveItem("minecraft:stick", lookup);
            fail("empty catalog has no known items");
        } catch (RpcException e) {
            assertEquals(ErrorCodes.NOT_FOUND, e.code);
        }
    }

    @Test
    public void resolvesByLocalizedDisplayNameFromLookupIndex() throws Exception {
        ItemLookup lookup = new ItemLookup(
            ItemNameIndex.parse(
                "Item Name,Item meta,Has NBT,Display Name\n" + "minecraft:planks,1,false,白桦木板\n"
                    + "minecraft:stick,0,false,木棍\n"),
            OreDictionaryLookup.NONE,
            ItemRegistryLookup.NONE);
        ItemStackData birch = lookup.resolveKnownItem("白桦木板", KNOWN);
        assertEquals("minecraft:planks", birch.item.registryName());
        assertEquals(1, birch.meta);
        assertEquals("minecraft:stick", lookup.resolveKnownItem("木棍", KNOWN).item.registryName());
        try {
            lookup.resolveKnownItem("木", KNOWN);
            fail("expected ambiguous localized query");
        } catch (RpcException e) {
            assertEquals(ErrorCodes.AMBIGUOUS, e.code);
        }
    }
}
