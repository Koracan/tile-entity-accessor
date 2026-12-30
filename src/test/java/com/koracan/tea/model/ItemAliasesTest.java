package com.koracan.tea.model;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.io.IOException;

import org.junit.After;
import org.junit.Test;

import com.google.gson.JsonObject;
import com.koracan.tea.ae.AeResourceViews;

public class ItemAliasesTest {

    @After
    public void cleanup() {
        ItemNameIndex.install(null);
    }

    @Test
    public void expandsAndAbbreviatesAliasForms() {
        assertEquals(ItemAliases.GMI_ITEM, ItemAliases.expandItem(":gmi"));
        assertEquals(ItemAliases.GMI_ITEM, ItemAliases.expandItem(":GMI"));
        assertEquals("minecraft:coal", ItemAliases.expandItem("minecraft:coal"));
        assertEquals(ItemAliases.GMI_ITEM, ItemAliases.expandQuery(":gmi"));
        assertEquals(ItemAliases.GMI_ITEM + "@11305", ItemAliases.expandQuery(":gmi@11305"));
        assertEquals("钢锭", ItemAliases.expandQuery("钢锭"));

        assertEquals(":gmi", ItemAliases.abbreviate(ItemAliases.GMI_ITEM));
        assertEquals("minecraft:coal", ItemAliases.abbreviate("minecraft:coal"));
        assertEquals(":gmi@11305", ItemAliases.abbreviateQuery(ItemAliases.GMI_ITEM + "@11305"));
        assertEquals(":gmi", ItemAliases.abbreviateQuery(":gmi"));
        assertEquals(":gmi@11305", ItemAliases.format(ItemAliases.GMI_ITEM, 11305));
        assertEquals(":gmi", ItemAliases.format(ItemAliases.GMI_ITEM, 0));
    }

    @Test
    public void stackAndQueryUseAliasAtBoundary() {
        ItemStackData steel = new ItemStackData(ItemAliases.GMI_ITEM, 11305, 3, "Steel Ingot", null, "");
        assertEquals(ItemAliases.GMI_ITEM, steel.item);
        assertTrue(ItemQuery.matches(steel, ":gmi"));
        assertTrue(ItemQuery.matches(steel, ":GMI@11305"));
        assertFalse(ItemQuery.matches(steel, ":gmi@11304"));
        JsonObject json = steel.toJson(false);
        assertEquals(
            ":gmi",
            json.get("item")
                .getAsString());
        assertEquals(
            11305,
            json.get("meta")
                .getAsInt());
    }

    @Test
    public void indexAndResourceViewsAcceptAlias() throws IOException {
        ItemNameIndex index = ItemNameIndex
            .parse("Item Name,Item ID,Item meta,Has NBT,Display Name\n" + "gregtech:gt.metaitem.01,1,11305,false,钢锭\n");
        ItemNameIndex.install(index);
        assertEquals(
            1,
            index.search(":gmi")
                .size());
        assertEquals(
            ItemNameIndex.MATCH_ITEM,
            index.search(":gmi")
                .get(0).kind);
        assertEquals(
            ":gmi",
            index.search("钢锭")
                .get(0).entry.toJson()
                    .get("item")
                    .getAsString());
        assertTrue(
            index.search(":gmi@11305")
                .size() == 1);

        JsonObject parsed = AeResourceViews.parseKey(
            new com.google.gson.JsonParser().parse("{\"kind\":\"item\",\"item\":\":gmi\",\"meta\":11305}")
                .getAsJsonObject(),
            "resource");
        assertEquals(
            ItemAliases.GMI_ITEM,
            parsed.get("item")
                .getAsString());
        assertEquals(
            11305,
            parsed.get("meta")
                .getAsInt());
    }
}
