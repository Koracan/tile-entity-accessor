package com.koracan.tea.model;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import java.io.IOException;
import java.util.List;

import org.junit.Test;

import com.google.gson.JsonObject;

public class ItemNameIndexTest {

    private static final String CSV = "\uFEFFItem Name,Item ID,Item meta,Has NBT,Display Name\r\n"
        + "gregtech:gt.metaitem.01,7715,11304,false,铸铁锭\r\n"
        + "gregtech:gt.metaitem.01,7715,11315,false,钢锭\r\n"
        + "minecraft:wool,35,0,false,羊毛\r\n"
        + "minecraft:wool,35,14,false,红色羊毛\r\n"
        + "minecraft:wool,35,14,false,红色羊毛\r\n"
        + "ExtraUtilities:unstableingot,4459,2,false,莫比乌斯\"稳定/不稳定\"锭\r\n"
        + "Botania:specialFlower,1,0,true,白雏菊\r\n"
        + "Botania:specialFlower,1,0,true,太阳花\r\n"
        + "EnderIO:item.darkSteel_helmet,2,0,false,玄钢头盔\r\n"
        + "EnderIO:item.darkSteel_helmet,2,0,true,玄钢头盔\r\n"
        + "abc\"quoted,9,0,false,\"引号, 与逗号\"\r\n";

    @Test
    public void parsesHeaderBomQuotesDuplicatesAndNbtFlags() throws IOException {
        ItemNameIndex index = ItemNameIndex.parse(CSV);
        assertTrue(index.isLoaded());
        assertFalse(index.isEmpty());
        assertEquals(10, index.size());
        assertEquals("莫比乌斯\"稳定/不稳定\"锭", index.displayZhFor("ExtraUtilities:unstableingot", 2, false));
        assertEquals("引号, 与逗号", index.displayZhFor("abc\"quoted", 0, false));
        assertEquals("玄钢头盔", index.displayZhFor("EnderIO:item.darkSteel_helmet", 0, true));
    }

    @Test
    public void ambiguousDisplayNameReturnsEmptyInsteadOfGuessing() throws IOException {
        ItemNameIndex index = ItemNameIndex.parse(CSV);
        assertEquals("", index.displayZhFor("Botania:specialFlower", 0, true));
        assertEquals("羊毛", index.displayZhFor("minecraft:wool", 0, true));
        assertEquals("", index.displayZhFor("minecraft:missing", 0, false));
    }

    @Test
    public void matchesChineseAliasesWithNormalization() throws IOException {
        ItemNameIndex index = ItemNameIndex.parse(CSV);
        assertTrue(index.matchesDisplay("gregtech:gt.metaitem.01", 11315, "钢锭"));
        assertTrue(index.matchesDisplay("gregtech:gt.metaitem.01", 11315, "钢"));
        assertTrue(index.matchesExactDisplay("gregtech:gt.metaitem.01", 11315, " 钢锭 "));
        assertTrue(index.matchesExactDisplay("minecraft:wool", 14, "红色羊毛"));
        assertFalse(index.matchesExactDisplay("minecraft:wool", 14, "羊毛"));
        assertTrue(index.matchesDisplay("minecraft:wool", 14, "羊毛"));
        assertFalse(index.matchesDisplay("minecraft:wool", 0, "钢锭"));
    }

    @Test
    public void searchRanksRegistryExactDisplayPrefixSubstring() throws IOException {
        ItemNameIndex index = ItemNameIndex.parse(CSV);
        List<ItemNameIndex.Match> exact = index.search("钢锭");
        assertEquals(1, exact.size());
        assertEquals("gregtech:gt.metaitem.01", exact.get(0).entry.item);
        assertEquals(ItemNameIndex.MATCH_EXACT, exact.get(0).kind);

        List<ItemNameIndex.Match> wool = index.search("羊毛");
        assertEquals(2, wool.size());
        assertEquals(ItemNameIndex.MATCH_EXACT, wool.get(0).kind);
        assertEquals(ItemNameIndex.MATCH_CONTAINS, wool.get(1).kind);

        List<ItemNameIndex.Match> byItem = index.search("minecraft:wool@14");
        assertEquals(1, byItem.size());
        assertEquals(ItemNameIndex.MATCH_ITEM, byItem.get(0).kind);

        List<ItemNameIndex.Match> best = index.bestMatches("羊毛", null);
        assertEquals(1, best.size());
        assertEquals("羊毛", best.get(0).entry.displayZh);
        List<ItemNameIndex.Match> filtered = index.bestMatches("羊毛", Integer.valueOf(14));
        assertEquals(1, filtered.size());
        assertEquals(14, filtered.get(0).entry.meta);
        assertTrue(
            index.search("不存在的物品")
                .isEmpty());
    }

    @Test
    public void stackJsonAndItemQueryUseLookupIndex() throws IOException {
        ItemNameIndex index = ItemNameIndex.parse(CSV);
        ItemLookup lookup = new ItemLookup(index, OreDictionaryLookup.NONE, ItemRegistryLookup.NONE);
        ItemStackData steel = new ItemStackData("gregtech:gt.metaitem.01", 11315, 3, "Steel Ingot", null, "");
        assertTrue(lookup.matches(steel, "钢锭"));
        assertTrue(lookup.matches(steel, "钢"));
        assertFalse(lookup.matches(steel, "铁"));
        JsonObject json = steel.toJson(false, lookup);
        assertEquals(
            "gregtech:gt.metaitem.01",
            json.get("item")
                .getAsString());
        assertEquals(
            "钢锭",
            json.get("displayZh")
                .getAsString());
        assertEquals(
            "Steel Ingot",
            json.get("display")
                .getAsString());
    }

    @Test
    public void malformedCsvReportsError() throws IOException {
        ItemNameIndex headerOnly = ItemNameIndex.parse("Item Name,Item meta,Has NBT,Display Name\n");
        assertTrue(headerOnly.isLoaded());
        assertTrue(headerOnly.isEmpty());
        try {
            ItemNameIndex.parse("Item Name,Item meta,Has NBT\nfoo,0,false\n");
            fail("expected missing display name column error");
        } catch (IOException expected) {
            assertTrue(
                expected.getMessage()
                    .contains("display name"));
        }
        try {
            ItemNameIndex.parse("Item Name,Item meta,Has NBT,Display Name\nfoo,notanint,false,x\n");
            fail("expected invalid meta error");
        } catch (IOException expected) {
            assertTrue(
                expected.getMessage()
                    .contains("item meta"));
        }
    }
}
