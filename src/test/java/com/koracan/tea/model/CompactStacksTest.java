package com.koracan.tea.model;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.io.IOException;

import org.junit.Test;

import com.google.gson.JsonObject;

public class CompactStacksTest {

    private static final String GMI_ITEM = "gregtech:gt.metaitem.01";

    private static ItemStackData item(String externalId, int meta, int count, String display, String digest) {
        return new ItemStackData(externalId, meta, count, display, null, digest);
    }

    private static ItemLookup lookup(String csv) throws IOException {
        return new ItemLookup(ItemNameIndex.parse(csv), OreDictionaryLookup.NONE, ItemRegistryLookup.NONE);
    }

    @Test
    public void itemTokenOmitsDefaultsAndIncludesMetaCountDigestInOrder() {
        assertEquals("minecraft:coal", CompactStacks.itemToken(item("minecraft:coal", 0, 1, "Coal", ""), 1));
        assertEquals("minecraft:coal@2", CompactStacks.itemToken(item("minecraft:coal", 2, 1, "Coal", ""), 1));
        assertEquals("minecraft:coal@-1", CompactStacks.itemToken(item("minecraft:coal", -1, 1, "Coal", ""), 1));
        assertEquals(":gmi@11305", CompactStacks.itemToken(item(GMI_ITEM, 11305, 1, "Steel Ingot", ""), 1));
        assertEquals("minecraft:coal*3", CompactStacks.itemToken(item("minecraft:coal", 0, 1, "Coal", ""), 3));
        assertEquals(
            ":gmi@11305*8!abc123",
            CompactStacks.itemToken(item(GMI_ITEM, 11305, 1, "Steel Ingot", "abc123"), 8));
        assertEquals(
            "minecraft:coal!deadbeef",
            CompactStacks.itemToken(item("minecraft:coal", 0, 1, "Coal", "deadbeef"), 1));
        assertEquals(
            "minecraft:coal@2*64!deadbeef",
            CompactStacks.itemToken(item("minecraft:coal", 2, 1, "Coal", "deadbeef"), 64));
        assertEquals("", CompactStacks.itemToken(null, 1));
    }

    @Test
    public void itemKeysUseIdentityWithOptionalMetaAndDigest() {
        assertEquals("minecraft:coal", CompactStacks.itemKey(item("minecraft:coal", 0, 5, "Coal", "")));
        assertEquals("minecraft:coal@2", CompactStacks.itemKey(item("minecraft:coal", 2, 1, "Charcoal", "")));
        assertEquals("minecraft:coal@-1", CompactStacks.itemKey(item("minecraft:coal", -1, 1, "Wildcard", "")));
        assertEquals(":gmi@11305", CompactStacks.itemKey(item(GMI_ITEM, 11305, 1, "Steel Ingot", "")));
        assertEquals("minecraft:coal", CompactStacks.itemKeyWithDigest(item("minecraft:coal", 0, 5, "Coal", "")));
        assertEquals(
            "minecraft:coal!deadbeef",
            CompactStacks.itemKeyWithDigest(item("minecraft:coal", 0, 5, "Coal", "deadbeef")));
        assertEquals(
            ":gmi@2!deadbeef",
            CompactStacks.itemKeyWithDigest(item(GMI_ITEM, 2, 5, "Steel Ingot", "deadbeef")));
        assertEquals("", CompactStacks.itemKey(null));
        assertEquals("", CompactStacks.itemKeyWithDigest(null));
    }

    @Test
    public void fluidKeysAndTokensAlwaysIncludeAmount() {
        FluidStackData water = new FluidStackData("water", 1000, "Water");
        assertEquals("~water", CompactStacks.fluidKey(water));
        assertEquals("~water*1000", CompactStacks.fluidToken(water, 1000));
        assertEquals("~water*1", CompactStacks.fluidToken(water, 1));
        assertEquals("~lava*0", CompactStacks.fluidToken(new FluidStackData("lava", 0, ""), 0));
        assertEquals("", CompactStacks.fluidKey(null));
        assertEquals("", CompactStacks.fluidToken(null, 1));
    }

    @Test
    public void suffixesAppendCraftableNameAndChance() {
        String base = ":gmi@2*4!deadbeef";
        assertEquals(base, CompactStacks.appendCraftable(base, false));
        assertEquals(base + "+", CompactStacks.appendCraftable(base, true));

        assertEquals(base, CompactStacks.appendInlineName(base, ""));
        assertEquals(base, CompactStacks.appendInlineName(base, null));
        assertEquals(base + "|Steel Ingot", CompactStacks.appendInlineName(base, "Steel Ingot"));

        assertEquals(base, CompactStacks.appendChance(base, 100, 100));
        assertEquals(base, CompactStacks.appendChance(base, 150, 100));
        assertEquals(base, CompactStacks.appendChance(base, 1, 0));
        assertEquals(base + "?0.1", CompactStacks.appendChance(base, 10, 100));
        assertEquals(base + "?0.5", CompactStacks.appendChance(base, 1, 2));
        assertEquals(base + "?0.0", CompactStacks.appendChance(base, 0, 100));
        assertEquals(base + "?" + Double.toString(1 / 3.0), CompactStacks.appendChance(base, 1, 3));

        String itemResource = CompactStacks.appendChance(
            CompactStacks.appendInlineName(
                CompactStacks
                    .appendCraftable(CompactStacks.itemToken(item("minecraft:coal", 2, 1, "Coal", "d1"), 4), true),
                "煤炭"),
            25,
            100);
        assertEquals("minecraft:coal@2*4!d1+|煤炭?0.25", itemResource);

        String fluidResource = CompactStacks.appendChance(CompactStacks.fluidToken(water(), 250), 1, 10);
        assertEquals("~water*250?0.1", fluidResource);
        assertEquals(
            "~water*250?0.1+",
            CompactStacks
                .appendCraftable(CompactStacks.appendChance(CompactStacks.fluidToken(water(), 250), 1, 10), true));
        assertEquals(
            "~water*250+|水?0.1",
            CompactStacks.appendChance(
                CompactStacks
                    .appendInlineName(CompactStacks.appendCraftable(CompactStacks.fluidToken(water(), 250), true), "水"),
                1,
                10));
    }

    private static FluidStackData water() {
        return new FluidStackData("water", 250, "Water");
    }

    @Test
    public void displayNamesPreferZhThenFallBackToDisplay() throws IOException {
        ItemLookup lookup = lookup(
            "Item Name,Item meta,Has NBT,Display Name\n" + "gregtech:gt.metaitem.01,11305,false,钢锭\n"
                + "minecraft:coal,2,true,木炭\n"
                + "minecraft:coal,2,false,煤炭\n");
        ItemStackData steel = item(GMI_ITEM, 11305, 1, "Steel Ingot", "");
        assertEquals("钢锭", CompactStacks.itemDisplayName(steel, lookup));

        ItemStackData otherMeta = item(GMI_ITEM, 11304, 1, "Steel Dust", "");
        assertEquals("Steel Dust", CompactStacks.itemDisplayName(otherMeta, lookup));

        ItemStackData noDisplay = item(GMI_ITEM, 11304, 1, "", "");
        assertEquals("", CompactStacks.itemDisplayName(noDisplay, lookup));

        assertEquals("Steel Ingot", CompactStacks.itemDisplayName(steel, null));
        assertEquals("Steel Ingot", CompactStacks.itemDisplayName(steel, ItemLookup.empty()));

        ItemStackData tagged = new ItemStackData("minecraft:coal", 2, 1, "Charcoal", new JsonObject(), "dig");
        assertEquals("木炭", CompactStacks.itemDisplayName(tagged, lookup));
        ItemStackData untagged = item("minecraft:coal", 2, 1, "Charcoal", "");
        assertEquals("煤炭", CompactStacks.itemDisplayName(untagged, lookup));

        assertEquals("", CompactStacks.itemDisplayName(null, lookup));

        assertEquals("Water", CompactStacks.fluidDisplayName(new FluidStackData("water", 1, "Water")));
        assertEquals("", CompactStacks.fluidDisplayName(new FluidStackData("water", 1, "")));
        assertEquals("", CompactStacks.fluidDisplayName(null));
    }

    @Test
    public void namesTableDedupesPreservesOrderAndOmitsEmpty() {
        CompactStacks.Names names = new CompactStacks.Names();
        assertTrue(names.isEmpty());
        JsonObject emptyOut = new JsonObject();
        names.addTo(emptyOut);
        assertFalse(emptyOut.has("names"));

        names.add("minecraft:coal", "Coal");
        names.add("minecraft:coal", "Other Coal");
        names.add("", "Ignored");
        names.add(null, "Ignored");
        names.add("minecraft:stone", "");
        names.add("minecraft:stone", null);
        assertFalse(names.isEmpty());

        names.addItem(item(":gmi", 11305, 1, "Steel Ingot", ""), "钢锭");
        names.addItem(item(GMI_ITEM, 11305, 1, "Steel Ingot", ""), "钢锭");
        names.addItem(item(":gmi", 11305, 1, "Steel Ingot", ""), "Different");
        names.addFluid(new FluidStackData("water", 1000, "Water"), "水");
        names.addFluid(new FluidStackData("water", 1, "Water"), "Water");

        JsonObject out = new JsonObject();
        out.addProperty("total", 3);
        names.addTo(out);
        assertTrue(out.has("names"));
        assertEquals(
            "{\"total\":3,\"names\":{\"minecraft:coal\":\"Coal\",\":gmi@11305\":\"钢锭\",\"~water\":\"水\"}}",
            out.toString());
    }
}
