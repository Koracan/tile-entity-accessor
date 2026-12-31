package com.koracan.tea.core;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertTrue;

import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.junit.Test;

import com.koracan.tea.model.ItemStackData;

public class ItemStacksTest {

    @Test
    public void aggregatesByIdentityAndSortsDeterministically() {
        ItemStackData coalA = TestData.stack("minecraft:coal", 0, 10, "Coal");
        ItemStackData coalB = TestData.stack("minecraft:coal", 0, 20, "Coal");
        ItemStackData charcoal = TestData.stack("minecraft:coal", 1, 4, "Charcoal");
        ItemStackData nbtCoal = TestData.nbtStack("minecraft:coal", 3, "Magic Coal", "digest");
        ItemStackData iron = TestData.stack("minecraft:iron_ingot", 0, 5, "Iron Ingot");
        ItemStackData empty = TestData.stack("minecraft:coal", 0, 0, "Coal");

        List<ItemStackData> aggregated = ItemStacks
            .aggregate(Arrays.asList(coalA, iron, charcoal, null, coalB, empty, nbtCoal));
        assertEquals(4, aggregated.size());
        assertEquals("minecraft:coal", aggregated.get(0).item.registryName());
        assertEquals(0, aggregated.get(0).meta);
        assertEquals("", aggregated.get(0).nbtDigest);
        assertEquals(30, aggregated.get(0).count);
        assertEquals("Coal", aggregated.get(0).display);
        assertEquals("minecraft:coal", aggregated.get(1).item.registryName());
        assertEquals(0, aggregated.get(1).meta);
        assertEquals("digest", aggregated.get(1).nbtDigest);
        assertEquals(3, aggregated.get(1).count);
        assertEquals("minecraft:coal", aggregated.get(2).item.registryName());
        assertEquals(1, aggregated.get(2).meta);
        assertEquals(4, aggregated.get(2).count);
        assertEquals("minecraft:iron_ingot", aggregated.get(3).item.registryName());
        assertEquals(5, aggregated.get(3).count);

        assertTrue(
            ItemStacks.aggregate(null)
                .isEmpty());
        assertTrue(
            ItemStacks.aggregate(Arrays.<ItemStackData>asList())
                .isEmpty());
    }

    @Test
    public void identityKeyAndAddHelpers() {
        ItemStackData coal = TestData.stack("minecraft:coal", 0, 1, "Coal");
        ItemStackData charcoal = TestData.stack("minecraft:coal", 1, 1, "Charcoal");
        ItemStackData nbtCoal = TestData.nbtStack("minecraft:coal", 1, "Magic Coal", "digest");
        assertEquals(ItemStacks.identityKey(coal), ItemStacks.identityKey(coal.withCount(64)));
        assertNotEquals(ItemStacks.identityKey(coal), ItemStacks.identityKey(charcoal));
        assertNotEquals(ItemStacks.identityKey(coal), ItemStacks.identityKey(nbtCoal));

        Map<String, ItemStackData> map = new LinkedHashMap<String, ItemStackData>();
        ItemStacks.add(map, coal, 5);
        ItemStacks.add(map, coal.withCount(9), 7);
        ItemStacks.add(map, coal, 0);
        assertEquals(1, map.size());
        assertEquals(
            12,
            map.values()
                .iterator()
                .next().count);
    }
}
