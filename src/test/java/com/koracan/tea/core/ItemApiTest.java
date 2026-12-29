package com.koracan.tea.core;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import java.io.IOException;

import org.junit.After;
import org.junit.Test;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.koracan.tea.model.ErrorCodes;
import com.koracan.tea.model.ItemNameIndex;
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

    @After
    public void cleanup() {
        ItemNameIndex.install(null);
    }

    @Test
    public void resolveReturnsRankedCandidatesAndPagination() throws IOException {
        ItemNameIndex.install(ItemNameIndex.parse(CSV));
        ItemApi api = new ItemApi();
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
        ItemApi api = new ItemApi();
        assertRpc(ErrorCodes.UNSUPPORTED, () -> api.resolve(json("{\"query\":\"石头\"}")));
        ItemNameIndex.install(ItemNameIndex.parse(CSV));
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

    private static void assertRpc(int code, Runnable action) {
        try {
            action.run();
            fail("expected RpcException " + code);
        } catch (RpcException ex) {
            assertEquals(code, ex.code);
        }
    }
}
