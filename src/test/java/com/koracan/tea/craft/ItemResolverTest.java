package com.koracan.tea.craft;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import java.util.Arrays;
import java.util.List;

import org.junit.After;
import org.junit.Test;

import com.google.gson.JsonArray;
import com.koracan.tea.model.ErrorCodes;
import com.koracan.tea.model.ItemNameIndex;
import com.koracan.tea.model.ItemStackData;
import com.koracan.tea.rpc.RpcException;

public class ItemResolverTest {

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

    @After
    public void cleanup() {
        ItemNameIndex.install(null);
    }

    @Test
    public void resolvesByRegistryNameMetaAndDisplay() {
        assertEquals("minecraft:stick", ItemResolver.resolve("minecraft:stick", KNOWN).item);
        assertEquals(1, ItemResolver.resolve("minecraft:stick", KNOWN).count);
        ItemStackData birch = ItemResolver.resolve("minecraft:planks@1", KNOWN);
        assertEquals(1, birch.meta);
        ItemStackData byDisplay = ItemResolver.resolve("Birch Wood Planks", KNOWN);
        assertEquals(1, byDisplay.meta);
        assertEquals("minecraft:stick", ItemResolver.resolve("Stick", KNOWN).item);
    }

    @Test
    public void ambiguousQueryThrowsWithDataList() {
        try {
            ItemResolver.resolve("minecraft:planks", KNOWN);
            fail("expected ambiguous");
        } catch (RpcException e) {
            assertEquals(ErrorCodes.AMBIGUOUS, e.code);
            assertTrue(e.data instanceof JsonArray);
            assertEquals(2, ((JsonArray) e.data).size());
        }
        try {
            ItemResolver.resolve("planks", KNOWN);
            fail("expected ambiguous display query");
        } catch (RpcException e) {
            assertEquals(ErrorCodes.AMBIGUOUS, e.code);
        }
    }

    @Test
    public void unknownQueryThrowsNotFound() {
        try {
            ItemResolver.resolve("minecraft:diamond", KNOWN);
            fail("expected not found");
        } catch (RpcException e) {
            assertEquals(ErrorCodes.NOT_FOUND, e.code);
        }
        try {
            ItemResolver.resolve("", KNOWN);
            fail("expected not found for empty query");
        } catch (RpcException e) {
            assertEquals(ErrorCodes.NOT_FOUND, e.code);
        }
    }

    @Test
    public void recipeCatalogDefaultResolveUsesKnownItems() {
        RecipeCatalog catalog = new Fakes.TestCatalog();
        try {
            catalog.resolveItem("minecraft:stick");
            fail("empty catalog has no known items");
        } catch (RpcException e) {
            assertEquals(ErrorCodes.NOT_FOUND, e.code);
        }
    }

    @Test
    public void resolvesByLocalizedDisplayNameFromInstalledIndex() throws Exception {
        ItemNameIndex.install(
            ItemNameIndex.parse(
                "Item Name,Item meta,Has NBT,Display Name\n" + "minecraft:planks,1,false,白桦木板\n"
                    + "minecraft:stick,0,false,木棍\n"));
        ItemStackData birch = ItemResolver.resolve("白桦木板", KNOWN);
        assertEquals("minecraft:planks", birch.item);
        assertEquals(1, birch.meta);
        assertEquals("minecraft:stick", ItemResolver.resolve("木棍", KNOWN).item);
        try {
            ItemResolver.resolve("木", KNOWN);
            fail("expected ambiguous localized query");
        } catch (RpcException e) {
            assertEquals(ErrorCodes.AMBIGUOUS, e.code);
        }
    }
}
