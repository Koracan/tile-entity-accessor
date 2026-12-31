package com.koracan.tea.core;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import java.io.IOException;

import org.junit.Test;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.koracan.tea.model.ErrorCodes;
import com.koracan.tea.model.FakeOreDictionary;
import com.koracan.tea.model.ItemLookup;
import com.koracan.tea.model.ItemNameIndex;
import com.koracan.tea.model.ItemRegistryLookup;
import com.koracan.tea.model.OreDictionaryLookup;
import com.koracan.tea.rpc.RpcException;

public class ItemApiTest {

    private static final String CSV = "Item Name,Item ID,Item meta,Has NBT,Display Name\n"
        + "minecraft:stone,1,0,false,石头\n"
        + "minecraft:wool,35,0,false,羊毛\n"
        + "minecraft:wool,35,14,false,红色羊毛\n"
        + "Botania:specialFlower,1,0,true,白雏菊\n"
        + "Botania:specialFlower,1,0,true,太阳花\n";

    private static JsonObject json(String text) {
        return new JsonParser().parse(text)
            .getAsJsonObject();
    }

    private static ItemLookup lookup(ItemNameIndex index, OreDictionaryLookup ores, ItemRegistryLookup registry) {
        return new ItemLookup(index, ores, registry);
    }

    @Test
    public void resolveReturnsRankedCandidatesAndPagination() throws IOException {
        ItemApi api = new ItemApi(lookup(ItemNameIndex.parse(CSV), OreDictionaryLookup.NONE, ItemRegistryLookup.NONE));
        JsonObject result = api.resolve(json("{\"query\":\"羊毛\"}"));
        assertEquals(
            "羊毛",
            result.get("query")
                .getAsString());
        assertEquals(
            2,
            result.get("total")
                .getAsInt());
        JsonObject first = result.getAsJsonArray("candidates")
            .get(0)
            .getAsJsonObject();
        assertEquals(
            "minecraft:wool",
            first.get("item")
                .getAsString());
        assertEquals(
            "羊毛",
            first.get("displayZh")
                .getAsString());
        assertEquals(
            "exact",
            first.get("match")
                .getAsString());
        assertEquals(
            14,
            result.getAsJsonArray("candidates")
                .get(1)
                .getAsJsonObject()
                .get("meta")
                .getAsInt());

        JsonObject page = api.resolve(json("{\"query\":\"羊毛\",\"limit\":1}"));
        assertEquals(
            1,
            page.getAsJsonArray("candidates")
                .size());
        assertEquals(
            "1",
            page.get("nextCursor")
                .getAsString());
        JsonObject page2 = api.resolve(json("{\"query\":\"羊毛\",\"limit\":1,\"cursor\":\"1\"}"));
        assertEquals(
            14,
            page2.getAsJsonArray("candidates")
                .get(0)
                .getAsJsonObject()
                .get("meta")
                .getAsInt());

        JsonObject nbt = api.resolve(json("{\"query\":\"白雏菊\"}"));
        assertEquals(
            true,
            nbt.getAsJsonArray("candidates")
                .get(0)
                .getAsJsonObject()
                .get("hasNbt")
                .getAsBoolean());
    }

    @Test
    public void resolveValidatesParamsAndMissingIndex() throws IOException {
        ItemApi missing = new ItemApi(ItemLookup.empty());
        assertRpc(ErrorCodes.UNSUPPORTED, () -> missing.resolve(json("{\"query\":\"石头\"}")));
        ItemApi api = new ItemApi(lookup(ItemNameIndex.parse(CSV), OreDictionaryLookup.NONE, ItemRegistryLookup.NONE));
        assertRpc(JsonParams.INVALID_PARAMS, () -> api.resolve(json("{}")));
        assertRpc(JsonParams.INVALID_PARAMS, () -> api.resolve(json("{\"query\":\"\"}")));
        assertRpc(JsonParams.INVALID_PARAMS, () -> api.resolve(json("{\"query\":\"石头\",\"limit\":0}")));
        assertRpc(JsonParams.INVALID_PARAMS, () -> api.resolve(json("{\"query\":\"石头\",\"cursor\":\"x\"}")));
        JsonObject none = api.resolve(json("{\"query\":\"不存在\"}"));
        assertEquals(
            0,
            none.get("total")
                .getAsInt());
        assertTrue(
            none.getAsJsonArray("candidates")
                .size() == 0);
    }

    @Test
    public void resolveFallsBackToRegistryForItemMetaMissingFromCsv() throws IOException {
        ItemRegistryLookup registry = new ItemRegistryLookup() {

            @Override
            public String canonicalName(String item) {
                if ("gregtech:gt.blockframes".equals(item)) return "gregtech:gt.blockframes";
                if ("minecraft:wool".equals(item)) return "minecraft:wool";
                return null;
            }

            @Override
            public String displayName(String item, int meta) {
                if ("gregtech:gt.blockframes".equals(item) && meta == 809) return "Frame (Steel)";
                if ("minecraft:wool".equals(item) && meta == 15) return "Black Wool";
                return "";
            }
        };
        ItemApi api = new ItemApi(lookup(ItemNameIndex.parse(CSV), OreDictionaryLookup.NONE, registry));

        JsonObject frame = api.resolve(json("{\"query\":\"gregtech:gt.blockframes@809\"}"));
        assertEquals(
            1,
            frame.get("total")
                .getAsInt());
        JsonObject frameCandidate = frame.getAsJsonArray("candidates")
            .get(0)
            .getAsJsonObject();
        assertEquals(
            "gregtech:gt.blockframes",
            frameCandidate.get("item")
                .getAsString());
        assertEquals(
            809,
            frameCandidate.get("meta")
                .getAsInt());
        assertEquals(
            "item",
            frameCandidate.get("match")
                .getAsString());
        assertEquals(
            "Frame (Steel)",
            frameCandidate.get("display")
                .getAsString());
        assertTrue(!frameCandidate.has("displayZh"));

        JsonObject wool = api.resolve(json("{\"query\":\"minecraft:wool@15\"}"));
        assertEquals(
            1,
            wool.get("total")
                .getAsInt());
        JsonObject woolCandidate = wool.getAsJsonArray("candidates")
            .get(0)
            .getAsJsonObject();
        assertEquals(
            15,
            woolCandidate.get("meta")
                .getAsInt());
        assertEquals(
            "Black Wool",
            woolCandidate.get("display")
                .getAsString());
        assertTrue(!woolCandidate.has("displayZh"));

        JsonObject csvRow = api.resolve(json("{\"query\":\"minecraft:wool@14\"}"));
        assertEquals(
            1,
            csvRow.get("total")
                .getAsInt());
        JsonObject csvCandidate = csvRow.getAsJsonArray("candidates")
            .get(0)
            .getAsJsonObject();
        assertEquals(
            "红色羊毛",
            csvCandidate.get("displayZh")
                .getAsString());
        assertTrue(!csvCandidate.has("display"));

        assertEquals(
            0,
            api.resolve(json("{\"query\":\"gregtech:gt.blockframes@x\"}"))
                .get("total")
                .getAsInt());
        assertEquals(
            0,
            api.resolve(json("{\"query\":\"missing:item@1\"}"))
                .get("total")
                .getAsInt());
    }

    private static void assertRpc(int code, Runnable action) {
        try {
            action.run();
            fail("expected RpcException " + code);
        } catch (RpcException ex) {
            assertEquals(code, ex.code);
        }
    }

    @Test
    public void resolveUsesCanonicalRegistryName() throws IOException {
        ItemRegistryLookup registry = new ItemRegistryLookup() {

            @Override
            public String canonicalName(String item) {
                if ("gregtech:gt.metaitem.01".equals(item)) return "gregtech:gt.metaitem.01";
                return null;
            }

            @Override
            public String displayName(String item, int meta) {
                if ("gregtech:gt.metaitem.01".equals(item) && meta == 11305) return "Steel Ingot";
                return "";
            }
        };
        ItemApi api = new ItemApi(lookup(ItemNameIndex.parse(CSV), OreDictionaryLookup.NONE, registry));
        JsonObject result = api.resolve(json("{\"query\":\"gregtech:gt.metaitem.01@11305\"}"));
        assertEquals(
            "gregtech:gt.metaitem.01@11305",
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
            "gregtech:gt.metaitem.01",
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
    }

    @Test
    public void resolveAddsOresAndSupportsOreDictionaryQueries() throws IOException {
        FakeOreDictionary ores = new FakeOreDictionary().register("ingotIron", "minecraft:iron_ingot", 0)
            .register("ingotIron", "gregtech:gt.metaitem.01", 11305)
            .register("ingotSteel", "gregtech:gt.metaitem.01", 11305)
            .register("wool", "minecraft:wool", 14);
        ItemRegistryLookup registry = new ItemRegistryLookup() {

            @Override
            public String canonicalName(String item) {
                if ("minecraft:iron_ingot".equals(item)) return item;
                if ("gregtech:gt.metaitem.01".equals(item)) return item;
                return null;
            }

            @Override
            public String displayName(String item, int meta) {
                if ("minecraft:iron_ingot".equals(item) && meta == 0) return "Iron Ingot";
                if ("gregtech:gt.metaitem.01".equals(item) && meta == 11305) return "Steel Ingot";
                return "";
            }
        };
        ItemApi api = new ItemApi(lookup(ItemNameIndex.parse(CSV), ores, registry));

        JsonObject redWool = api.resolve(json("{\"query\":\"红色羊毛\"}"));
        JsonObject woolCandidate = redWool.getAsJsonArray("candidates")
            .get(0)
            .getAsJsonObject();
        assertEquals(
            "wool",
            woolCandidate.getAsJsonArray("ores")
                .get(0)
                .getAsString());

        JsonObject steel = api.resolve(json("{\"query\":\"gregtech:gt.metaitem.01@11305\"}"));
        JsonObject steelCandidate = steel.getAsJsonArray("candidates")
            .get(0)
            .getAsJsonObject();
        assertEquals(
            2,
            steelCandidate.getAsJsonArray("ores")
                .size());
        assertEquals(
            "ingotIron",
            steelCandidate.getAsJsonArray("ores")
                .get(0)
                .getAsString());
        assertEquals(
            "ingotSteel",
            steelCandidate.getAsJsonArray("ores")
                .get(1)
                .getAsString());

        JsonObject byOre = api.resolve(json("{\"query\":\"ingotIron\"}"));
        assertEquals(
            2,
            byOre.get("total")
                .getAsInt());
        JsonObject first = byOre.getAsJsonArray("candidates")
            .get(0)
            .getAsJsonObject();
        assertEquals(
            "gregtech:gt.metaitem.01",
            first.get("item")
                .getAsString());
        assertEquals(
            11305,
            first.get("meta")
                .getAsInt());
        assertEquals(
            "Steel Ingot",
            first.get("display")
                .getAsString());
        assertEquals(
            ItemApi.MATCH_ORE,
            first.get("match")
                .getAsString());
        assertEquals(
            "ingotIron",
            first.getAsJsonArray("ores")
                .get(0)
                .getAsString());
        JsonObject second = byOre.getAsJsonArray("candidates")
            .get(1)
            .getAsJsonObject();
        assertEquals(
            "minecraft:iron_ingot",
            second.get("item")
                .getAsString());
        assertEquals(
            ItemApi.MATCH_ORE,
            second.get("match")
                .getAsString());
    }
}
