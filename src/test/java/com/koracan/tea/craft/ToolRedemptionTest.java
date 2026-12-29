package com.koracan.tea.craft;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.fail;

import org.junit.Test;

import com.google.gson.JsonObject;
import com.koracan.tea.model.ErrorCodes;
import com.koracan.tea.model.ItemStackData;
import com.koracan.tea.model.TeaException;

public class ToolRedemptionTest {

    private static JsonObject longTag(long value) {
        JsonObject tag = new JsonObject();
        tag.addProperty("type", "long");
        tag.addProperty("value", Long.toString(value));
        return tag;
    }

    private static JsonObject byteTag(int value) {
        JsonObject tag = new JsonObject();
        tag.addProperty("type", "byte");
        tag.addProperty("value", value);
        return tag;
    }

    private static ItemStackData gtTool(int meta, long maxDamage, long damage) {
        JsonObject rootValue = new JsonObject();
        JsonObject stats = new JsonObject();
        stats.addProperty("type", "compound");
        JsonObject statsValue = new JsonObject();
        statsValue.add("MaxDamage", longTag(maxDamage));
        statsValue.add("Damage", longTag(damage));
        stats.add("value", statsValue);
        rootValue.add("GT.ToolStats", stats);
        JsonObject root = new JsonObject();
        root.addProperty("type", "compound");
        root.add("value", rootValue);
        return new ItemStackData(ToolRedemption.GT_TOOL_ITEM, meta, 1, "", root, "digest");
    }

    private static ItemStackData withStatsTag(ItemStackData tool, String key, JsonObject tag) {
        JsonObject root = tool.nbt;
        JsonObject stats = root.getAsJsonObject("value")
            .getAsJsonObject("GT.ToolStats")
            .getAsJsonObject("value");
        stats.add(key, tag);
        return tool;
    }

    private static ItemStackData withRootTag(ItemStackData tool, String key, JsonObject tag) {
        tool.nbt.getAsJsonObject("value")
            .add(key, tag);
        return tool;
    }

    private static void expectCode(int code, ItemStackData stack) {
        try {
            ToolRedemption.prepare(stack);
            fail("expected TeaException " + code);
        } catch (TeaException e) {
            assertEquals(code, e.code);
        }
    }

    @Test
    public void convertsWholeRemainingDurabilityToSingleUseTools() {
        ToolRedemption.Redemption redemption = ToolRedemption.prepare(gtTool(10, 10000L, 1000L));
        assertEquals(9000L, redemption.remainingDurability);
        assertEquals(200, redemption.durabilityPerUse);
        assertEquals(45, redemption.uses);
        assertEquals(0L, redemption.unusedDurability);
        assertEquals(ToolRedemption.ToolType.SAW, redemption.type);
        assertEquals(ToolRedemption.SINGLE_USE_TOOL_ITEM, redemption.redeemed.item);
        assertEquals(7, redemption.redeemed.meta);
        assertEquals(45, redemption.redeemed.count);
    }

    @Test
    public void reportsDurabilityRemainderBelowOneUse() {
        ToolRedemption.Redemption redemption = ToolRedemption.prepare(gtTool(10, 10000L, 7500L));
        assertEquals(2500L, redemption.remainingDurability);
        assertEquals(12, redemption.uses);
        assertEquals(100L, redemption.unusedDurability);
    }

    @Test
    public void mapsEverySupportedToolType() {
        long[] expectedPerUse = new long[] { 400, 800, 100, 400, 400, 800, 400, 200 };
        int[] expectedMeta = new int[] { 0, 1, 2, 3, 4, 5, 6, 7 };
        ToolRedemption.ToolType[] types = ToolRedemption.ToolType.values();
        assertEquals(expectedPerUse.length, types.length);
        for (int i = 0; i < types.length; i++) {
            ToolRedemption.ToolType type = types[i];
            assertEquals(type.durabilityPerUse, (int) expectedPerUse[i]);
            assertEquals(type.singleUseMeta, expectedMeta[i]);
            ToolRedemption.Redemption redemption = ToolRedemption
                .prepare(gtTool(type.gtMeta, type.durabilityPerUse * 10L, 0L));
            assertEquals(10, redemption.uses);
            assertEquals(type.singleUseMeta, redemption.redeemed.meta);
        }
    }

    @Test
    public void rejectsUnsupportedOrInvalidTools() {
        expectCode(ErrorCodes.UNSUPPORTED, new ItemStackData("minecraft:iron_pickaxe", 0, 1, "", null, ""));
        expectCode(ErrorCodes.BAD_STATE, new ItemStackData(ToolRedemption.SINGLE_USE_TOOL_ITEM, 7, 1, "", null, ""));
        expectCode(ErrorCodes.UNSUPPORTED, gtTool(999, 1000L, 0L));
        expectCode(ErrorCodes.BAD_STATE, new ItemStackData(ToolRedemption.GT_TOOL_ITEM, 10, 1, "", null, ""));
        expectCode(ErrorCodes.BAD_STATE, gtTool(10, 0L, 0L));
        expectCode(ErrorCodes.BAD_STATE, gtTool(10, 1000L, 1000L));
        expectCode(ErrorCodes.BAD_STATE, gtTool(10, 1000L, 801L));
        expectCode(ErrorCodes.BAD_STATE, gtTool(10, 1000L, 999L));
        expectCode(ErrorCodes.BAD_STATE, gtTool(10, 1000L, 0L).withCount(2));
        expectCode(ErrorCodes.BAD_STATE, withStatsTag(gtTool(10, 1000L, 0L), "Damage", longTag(-1L)));
        expectCode(ErrorCodes.UNSUPPORTED, withStatsTag(gtTool(10, 1000L, 0L), "Electric", byteTag(1)));
        expectCode(ErrorCodes.UNSUPPORTED, withRootTag(gtTool(10, 1000L, 0L), "Unbreakable", byteTag(1)));
        expectCode(ErrorCodes.BAD_STATE, withStatsTag(gtTool(10, 1000L, 0L), "MaxDamage", longTag(-1L)));
    }

    @Test
    public void acceptsNumericLongValueShape() {
        ItemStackData tool = gtTool(10, 10000L, 9000L);
        JsonObject stats = tool.nbt.getAsJsonObject("value")
            .getAsJsonObject("GT.ToolStats")
            .getAsJsonObject("value");
        JsonObject max = new JsonObject();
        max.addProperty("type", "long");
        max.addProperty("value", 10000L);
        stats.add("MaxDamage", max);
        ToolRedemption.Redemption redemption = ToolRedemption.prepare(tool);
        assertEquals(5, redemption.uses);
    }

}
