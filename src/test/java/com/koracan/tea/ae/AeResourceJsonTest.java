package com.koracan.tea.ae;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTTagInt;
import net.minecraft.nbt.NBTTagList;

import org.junit.Test;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.koracan.tea.mc.McItemCodec;
import com.koracan.tea.mc.NbtJson;
import com.koracan.tea.model.FluidStackData;
import com.koracan.tea.model.ItemLookup;
import com.koracan.tea.model.ItemStackData;
import com.koracan.tea.rpc.RpcException;

public class AeResourceJsonTest {

    public static class DisplayItem extends Item {

        @Override
        public String getItemStackDisplayName(ItemStack stack) {
            return "Consistency Item";
        }
    }

    private static JsonObject json(String text) {
        return new JsonParser().parse(text)
            .getAsJsonObject();
    }

    private static NBTTagCompound complexTag() {
        NBTTagCompound root = new NBTTagCompound();
        root.setInteger("charge", 9);
        root.setLong("big", 1234567890123456789L);
        root.setString("owner", "steve");
        root.setByteArray("bytes", new byte[] { 1, -1, 127 });
        NBTTagList list = new NBTTagList();
        list.appendTag(new NBTTagInt(1));
        list.appendTag(new NBTTagInt(2));
        root.setTag("ints", list);
        NBTTagCompound nested = new NBTTagCompound();
        nested.setBoolean("flag", true);
        root.setTag("nested", nested);
        return root;
    }

    @Test
    public void nbtDigestIsConsistentBetweenMcAndAeConversion() {
        NBTTagCompound tag = complexTag();
        ItemStack mcStack = new ItemStack(new DisplayItem(), 1, 3);
        mcStack.setTagCompound(tag);

        ItemStackData mcData = McItemCodec.toData(mcStack);
        ItemStackData aeData = AeItemConverter.fromItemStack(mcStack, 5L);
        ItemStackData aeFields = AeItemConverter.fromFields("alpha:item", 3, 5, "Consistency Item", tag);
        String expected = NbtJson.digest(NbtJson.toJson(tag));
        assertEquals(expected, mcData.nbtDigest);
        assertEquals(expected, aeData.nbtDigest);
        assertEquals(expected, aeFields.nbtDigest);
        assertEquals(expected, AeNbtJson.digest(tag));
        assertEquals(NbtJson.toJson(tag), AeNbtJson.toJson(tag));
    }

    @Test
    public void itemResourceJsonShapeAndNbtFlag() {
        NBTTagCompound tag = new NBTTagCompound();
        tag.setInteger("x", 1);
        JsonObject nbt = NbtJson.toJson(tag);
        String digest = NbtJson.digest(nbt);
        ItemStackData data = new ItemStackData("minecraft:coal", 2, 1, "Coal", nbt, digest);

        JsonObject compact = AeResourceViews.itemToJson(data, 5000000000L, false, ItemLookup.empty());
        assertEquals(
            "item",
            compact.get("kind")
                .getAsString());
        assertEquals(
            "minecraft:coal",
            compact.get("item")
                .getAsString());
        assertEquals(
            2,
            compact.get("meta")
                .getAsInt());
        assertEquals(
            5000000000L,
            compact.get("count")
                .getAsLong());
        assertEquals(
            "Coal",
            compact.get("display")
                .getAsString());
        assertEquals(
            digest,
            compact.get("nbtDigest")
                .getAsString());
        assertFalse(compact.has("nbt"));

        JsonObject full = AeResourceViews.itemToJson(data, 1L, true, ItemLookup.empty());
        assertEquals(nbt, full.get("nbt"));
        assertEquals(
            digest,
            full.get("nbtDigest")
                .getAsString());

        ItemStackData noMetaNoNbt = new ItemStackData("minecraft:stone", 0, 1, "", null, "");
        JsonObject plain = AeResourceViews.itemToJson(noMetaNoNbt, 3L, true, ItemLookup.empty());
        assertFalse(plain.has("meta"));
        assertFalse(plain.has("display"));
        assertFalse(plain.has("nbtDigest"));
        assertFalse(plain.has("nbt"));
        assertNull(AeResourceViews.itemToJson(null, 1L, false, ItemLookup.empty()));
    }

    @Test
    public void fluidResourceJsonShape() {
        JsonObject json = AeResourceViews.fluidToJson(new FluidStackData("water", 1500, "Water"));
        assertEquals(
            "fluid",
            json.get("kind")
                .getAsString());
        assertEquals(
            "water",
            json.get("fluid")
                .getAsString());
        assertEquals(
            1500,
            json.get("amount")
                .getAsInt());
        assertEquals(
            "Water",
            json.get("display")
                .getAsString());

        JsonObject plain = AeResourceViews.fluidToJson(new FluidStackData("lava", 50, ""));
        assertFalse(plain.has("display"));
        assertNull(AeResourceViews.fluidToJson(null));
    }

    @Test
    public void keysIdentifyTypeWithoutCount() {
        ItemStackData coal = new ItemStackData("minecraft:coal", 0, 12, "Coal", null, "");
        ItemStackData coalMeta = new ItemStackData("minecraft:coal", 2, 12, "Charcoal", null, "");
        ItemStackData tagged = new ItemStackData("minecraft:coal", 0, 12, "Coal", null, "abc123");
        assertEquals("minecraft:coal\u00000\u0000", AeResourceViews.key(coal));
        assertEquals("minecraft:coal\u00002\u0000", AeResourceViews.key(coalMeta));
        assertEquals("minecraft:coal\u00000\u0000abc123", AeResourceViews.key(tagged));
        assertEquals("water", AeResourceViews.key(new FluidStackData("water", 1000)));
        assertEquals("", AeResourceViews.key((ItemStackData) null));
        assertEquals("", AeResourceViews.key((FluidStackData) null));
    }

    @Test
    public void queryMatchingIsCaseInsensitiveForItemsAndFluids() {
        ItemStackData coal = new ItemStackData("minecraft:coal", 2, 1, "Charcoal", null, "");
        assertTrue(AeResourceViews.matchesItemQuery(coal, "minecraft:coal", ItemLookup.empty()));
        assertTrue(AeResourceViews.matchesItemQuery(coal, "MINECRAFT:COAL@2", ItemLookup.empty()));
        assertTrue(AeResourceViews.matchesItemQuery(coal, "CHARCOAL", ItemLookup.empty()));
        assertFalse(AeResourceViews.matchesItemQuery(coal, "missing", ItemLookup.empty()));
        assertTrue(AeResourceViews.matchesItemQuery(coal, "", ItemLookup.empty()));
        assertTrue(AeResourceViews.matchesItemQuery(coal, null, ItemLookup.empty()));
        assertFalse(AeResourceViews.matchesItemQuery(null, "x", ItemLookup.empty()));

        FluidStackData water = new FluidStackData("water", 1000, "Water");
        assertTrue(AeResourceViews.matchesFluidQuery(water, "WATER"));
        assertTrue(AeResourceViews.matchesFluidQuery(water, "wat"));
        assertFalse(AeResourceViews.matchesFluidQuery(water, "lava"));
        assertTrue(AeResourceViews.matchesFluidQuery(water, ""));
        assertFalse(AeResourceViews.matchesFluidQuery(null, "x"));
    }

    private static ResourceParser parser() {
        return new ResourceParser(TestLookups.permissive());
    }

    private static ResourceRef parseKey(JsonObject key) {
        return parser().parseKey(AeRequestParams.nested(key, "resource"), "resource");
    }

    @Test
    public void parseKeyNormalizesResourceKeys() {
        ResourceRef item = parseKey(
            json("{\"kind\":\"item\",\"item\":\"minecraft:coal\",\"meta\":0,\"nbtDigest\":\"\",\"count\":5}"));
        assertEquals("minecraft:coal", item.item.registryName());
        assertEquals(0, item.meta);
        assertEquals("", item.nbtDigest);
        assertTrue(item.isItem());

        ResourceRef tagged = parseKey(
            json("{\"kind\":\"item\",\"item\":\"minecraft:coal\",\"meta\":2,\"nbtDigest\":\"abc\"}"));
        assertEquals(2, tagged.meta);
        assertEquals("abc", tagged.nbtDigest);

        ResourceRef fluid = parseKey(json("{\"kind\":\"fluid\",\"fluid\":\"water\",\"amount\":1000}"));
        assertTrue(fluid.isFluid());
        assertEquals("water", fluid.fluid);
    }

    @Test
    public void parseKeyRejectsInvalidKeys() {
        assertInvalidKey(null);
        assertInvalidKey(json("{}"));
        assertInvalidKey(json("{\"kind\":\"other\",\"item\":\"a\"}"));
        assertInvalidKey(json("{\"kind\":\"item\"}"));
        assertInvalidKey(json("{\"kind\":\"item\",\"item\":\"\"}"));
        assertInvalidKey(json("{\"kind\":\"item\",\"item\":\"a\",\"meta\":-1}"));
        assertInvalidKey(json("{\"kind\":\"item\",\"item\":\"a\",\"meta\":\"x\"}"));
        assertInvalidKey(json("{\"kind\":\"item\",\"item\":\"a\",\"nbtDigest\":5}"));
        assertInvalidKey(json("{\"kind\":\"fluid\"}"));
        assertInvalidKey(json("{\"kind\":\"fluid\",\"fluid\":\"\"}"));
        assertInvalidKey(json("{\"kind\":5,\"item\":\"a\"}"));
    }

    private static void assertInvalidKey(JsonObject key) {
        try {
            parseKey(key);
            fail("expected RpcException");
        } catch (RpcException e) {
            assertEquals(-32602, e.code);
        }
    }

    @Test
    public void parseSpecNormalizesIdentityCountAndNbt() {
        ResourceStack stack = parser().parseSpec(
            AeRequestParams.nested(json("{\"item\":\"minecraft:coal\",\"meta\":2,\"count\":5}"), "resource"),
            "resource",
            1L,
            false);
        assertEquals("minecraft:coal", stack.item.registryName());
        assertEquals(2, stack.meta);
        assertEquals(5L, stack.count);
        assertTrue(stack.isItem());

        ResourceStack fluid = parser().parseSpec(
            AeRequestParams.nested(json("{\"kind\":\"fluid\",\"fluid\":\"water\",\"amount\":1000}"), "resource"),
            "resource",
            1L,
            false);
        assertTrue(fluid.isFluid());
        assertEquals("water", fluid.fluid);
        assertEquals(1000L, fluid.count);
    }

    @Test
    public void parseSpecRejectsInvalidSpecs() {
        assertInvalidStack(null);
        assertInvalidStack(json("{}"));
        assertInvalidStack(json("{\"kind\":\"bogus\",\"item\":\"a\"}"));
        assertInvalidStack(json("{\"item\":\"a\",\"fluid\":\"water\"}"));
        assertInvalidStack(json("{\"kind\":\"item\"}"));
        assertInvalidStack(json("{\"kind\":\"item\",\"item\":\"\"}"));
        assertInvalidStack(json("{\"kind\":\"item\",\"item\":\"a\",\"meta\":-1}"));
        assertInvalidStack(json("{\"kind\":\"item\",\"item\":\"a\",\"count\":0}"));
        assertInvalidStack(json("{\"kind\":\"item\",\"item\":\"a\",\"count\":-3}"));
        assertInvalidStack(json("{\"kind\":\"item\",\"item\":\"a\",\"nbt\":\"not-an-object\"}"));
        assertInvalidStack(json("{\"kind\":\"item\",\"item\":\"a\",\"nbt\":{\"type\":\"bogus\",\"value\":1}}"));
        assertInvalidStack(json("{\"kind\":\"item\",\"item\":\"a\",\"nbtDigest\":\"abc\"}"));
        assertInvalidStack(json("{\"kind\":\"fluid\"}"));
        assertInvalidStack(json("{\"kind\":\"fluid\",\"fluid\":\"\"}"));
        assertInvalidStack(json("{\"kind\":\"fluid\",\"fluid\":\"water\",\"amount\":0}"));
        try {
            parser().parseSpec(
                AeRequestParams.nested(json("{\"kind\":\"item\",\"item\":\"a\"}"), "resource"),
                "resource",
                0L,
                false);
            fail("expected RpcException for non-positive default count");
        } catch (RpcException e) {
            assertEquals(-32602, e.code);
        }
        try {
            new ResourceParser(ItemLookup.empty()).parseSpec(
                AeRequestParams.nested(json("{\"kind\":\"item\",\"item\":\"minecraft:coal\"}"), "resource"),
                "resource",
                1L,
                false);
            fail("expected RpcException for unknown item with empty lookup");
        } catch (RpcException e) {
            assertEquals(-32602, e.code);
        }
    }

    private static void assertInvalidStack(JsonObject spec) {
        try {
            parser().parseSpec(AeRequestParams.nested(spec, "resource"), "resource", 1L, false);
            fail("expected RpcException");
        } catch (RpcException e) {
            assertEquals(-32602, e.code);
        }
    }
}
