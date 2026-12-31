package com.koracan.tea.model;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import java.io.IOException;

import org.junit.Test;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.koracan.tea.ae.AeResourceViews;
import com.koracan.tea.ae.ResourceParser;
import com.koracan.tea.ae.ResourceRef;
import com.koracan.tea.ae.ResourceStack;
import com.koracan.tea.core.ItemApi;
import com.koracan.tea.rpc.Params;
import com.koracan.tea.rpc.RpcException;

public class ItemIdentityTest {

    private static final String GMI_ITEM = "gregtech:gt.metaitem.01";
    private static final String CSV = "Item Name,Item meta,Has NBT,Display Name\n"
        + "gregtech:gt.metaitem.01,11305,false,钢锭\n";

    private static JsonObject json(String text) {
        return new JsonParser().parse(text)
            .getAsJsonObject();
    }

    private static ItemRegistryLookup registry() {
        return new ItemRegistryLookup() {

            @Override
            public String canonicalName(String item) {
                return GMI_ITEM.equals(item) ? item : null;
            }

            @Override
            public String displayName(String item, int meta) {
                return GMI_ITEM.equals(item) && meta == 11305 ? "Steel Ingot" : "";
            }
        };
    }

    private static ItemLookup lookup(ItemNameIndex index) {
        return new ItemLookup(index, OreDictionaryLookup.NONE, registry());
    }

    @Test
    public void itemIdExpandsAtInputAndAbbreviatesAtOutput() {
        ItemId id = ItemId.fromExternal(":gmi");
        assertEquals(GMI_ITEM, id.registryName());
        assertEquals(":gmi", id.externalId());
        assertEquals(":gmi@11305", id.externalId(11305));
        assertEquals(":gmi", id.toString());
        assertEquals(id, ItemId.fromExternal(":GMI"));
        assertEquals(id, ItemId.of(GMI_ITEM));

        ItemId coal = ItemId.fromExternal("minecraft:coal");
        assertEquals("minecraft:coal", coal.registryName());
        assertEquals("minecraft:coal", coal.externalId());

        ItemQueryText query = ItemQueryText.of(":gmi@11305");
        assertEquals(GMI_ITEM + "@11305", query.expanded());
        assertEquals(":gmi@11305", query.external());
        assertEquals(
            "钢锭",
            ItemQueryText.of("钢锭")
                .external());
    }

    @Test
    public void stackKeepsFullNameInternallyAndAliasAtBoundary() {
        ItemStackData steel = new ItemStackData(GMI_ITEM, 11305, 3, "Steel Ingot", null, "");
        assertEquals(GMI_ITEM, steel.item.registryName());
        ItemLookup lookup = new ItemLookup(ItemNameIndex.empty(), OreDictionaryLookup.NONE, ItemRegistryLookup.NONE);
        assertTrue(lookup.matches(steel, ":gmi"));
        assertTrue(lookup.matches(steel, ":GMI@11305"));
        assertFalse(lookup.matches(steel, ":gmi@11304"));

        JsonObject json = steel.toJson(false, lookup);
        assertEquals(
            ":gmi",
            json.get("item")
                .getAsString());
        assertEquals(
            11305,
            json.get("meta")
                .getAsInt());
        assertEquals("3x :gmi@11305 (Steel Ingot)", steel.toString());
    }

    @Test
    public void nameIndexAndResourceBoundariesAcceptAlias() throws IOException {
        ItemNameIndex index = ItemNameIndex.parse(CSV);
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
        assertEquals(
            1,
            index.search(":gmi@11305")
                .size());

        ItemLookup lookup = lookup(index);
        ResourceParser parser = new ResourceParser(lookup);
        ResourceRef key = parser
            .parseKey(Params.of(json("{\"kind\":\"item\",\"item\":\":gmi\",\"meta\":11305}")), "resource");
        assertEquals(GMI_ITEM, key.item.registryName());
        assertEquals(11305, key.meta);

        ResourceStack stack = parser
            .parseSpec(Params.of(json("{\"item\":\":gmi@11305\",\"count\":2}")), "resource", 1L, false);
        assertEquals(GMI_ITEM, stack.item.registryName());
        assertEquals(11305, stack.meta);
        JsonObject stackJson = AeResourceViews.stackToJson(stack, false, lookup);
        assertEquals(
            ":gmi",
            stackJson.get("item")
                .getAsString());
        assertEquals(
            11305,
            stackJson.get("meta")
                .getAsInt());
        assertEquals(
            ":gmi",
            AeResourceViews.itemToJson(stack.itemData(), 2L, false, lookup)
                .get("item")
                .getAsString());
    }

    @Test
    public void resolveAndErrorsUseAliasAtBoundary() throws IOException {
        ItemLookup lookup = lookup(ItemNameIndex.parse("Item Name,Item meta,Has NBT,Display Name\n"));
        ItemApi api = new ItemApi(lookup);
        JsonObject result = api.resolve(json("{\"query\":\":gmi@11305\"}"));
        assertEquals(
            ":gmi@11305",
            result.get("query")
                .getAsString());
        assertEquals(
            1,
            result.get("total")
                .getAsInt());
        JsonObject candidate = result.getAsJsonArray("candidates")
            .get(0)
            .getAsJsonObject();
        assertEquals(
            ":gmi",
            candidate.get("item")
                .getAsString());
        assertEquals(
            11305,
            candidate.get("meta")
                .getAsInt());
        assertEquals(
            "Steel Ingot",
            candidate.get("display")
                .getAsString());

        try {
            lookup.resolveKnownItem(
                ":gmi",
                java.util.Arrays.asList(
                    new ItemStackData(GMI_ITEM, 11304, 1, "", null, ""),
                    new ItemStackData(GMI_ITEM, 11305, 1, "", null, "")));
            fail("expected ambiguous alias query");
        } catch (RpcException e) {
            assertTrue(
                e.getMessage()
                    .contains(":gmi"));
            JsonArray data = (JsonArray) e.data;
            assertEquals(
                ":gmi",
                data.get(0)
                    .getAsJsonObject()
                    .get("item")
                    .getAsString());
        }
    }
}
