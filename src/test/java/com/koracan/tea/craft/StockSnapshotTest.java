package com.koracan.tea.craft;

import static com.koracan.tea.craft.Fakes.stack;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.util.List;

import org.junit.Test;

import com.koracan.tea.model.ItemLookup;
import com.koracan.tea.model.ItemStackData;

public class StockSnapshotTest {

    @Test
    public void addAggregatesSameIdentityAndCountsMatchPatterns() {
        StockSnapshot stock = new StockSnapshot();
        stock.add(stack("minecraft:planks", 0, 3));
        stock.add(stack("minecraft:planks", 0, 2));
        stock.add(stack("minecraft:planks", 1, 5));
        stock.add(stack("minecraft:stick", 0, 4));
        stock.add(null);
        stock.add(stack("minecraft:coal", 0, 0));

        assertEquals(5, stock.count(new ItemPattern("minecraft:planks", 0), ItemLookup.empty()));
        assertEquals(10, stock.count(new ItemPattern("minecraft:planks", -1), ItemLookup.empty()));
        assertEquals(4, stock.count(new ItemPattern("minecraft:stick", 0), ItemLookup.empty()));
        assertEquals(0, stock.count(new ItemPattern("minecraft:coal", 0), ItemLookup.empty()));
        assertEquals(14, stock.totalCount());
        assertEquals(
            3,
            stock.entries()
                .size());
    }

    @Test
    public void takeConsumesInInsertionOrderAndReturnsTakenAmount() {
        StockSnapshot stock = new StockSnapshot();
        stock.add(stack("minecraft:planks", 0, 2));
        stock.add(stack("minecraft:planks", 1, 3));

        assertEquals(4, stock.take(new ItemPattern("minecraft:planks", -1), 4, ItemLookup.empty()));
        assertEquals(0, stock.count(new ItemPattern("minecraft:planks", 0), ItemLookup.empty()));
        assertEquals(1, stock.count(new ItemPattern("minecraft:planks", 1), ItemLookup.empty()));
        assertEquals(1, stock.take(new ItemPattern("minecraft:planks", -1), 5, ItemLookup.empty()));
        assertEquals(0, stock.take(new ItemPattern("minecraft:planks", -1), 5, ItemLookup.empty()));
        assertTrue(stock.isEmpty());
    }

    @Test
    public void takeDetailedReturnsConcretePrototypesAndLeavesZeroEntriesRemoved() {
        StockSnapshot stock = new StockSnapshot();
        stock.add(stack("minecraft:planks", 0, 2));
        stock.add(stack("minecraft:planks", 1, 3));

        List<ItemStackData> taken = stock.takeDetailed(new ItemPattern("minecraft:planks", -1), 3, ItemLookup.empty());
        assertEquals(2, taken.size());
        assertEquals(0, taken.get(0).meta);
        assertEquals(2, taken.get(0).count);
        assertEquals(1, taken.get(1).meta);
        assertEquals(1, taken.get(1).count);
        assertEquals(
            1,
            stock.entries()
                .size());
        assertEquals(
            2,
            stock.entries()
                .get(0).count);
    }

    @Test
    public void copyIsIndependent() {
        StockSnapshot stock = StockSnapshot.of(stack("minecraft:log", 0, 1));
        StockSnapshot copy = stock.copy();
        copy.take(new ItemPattern("minecraft:log", -1), 1, ItemLookup.empty());
        assertEquals(1, stock.count(new ItemPattern("minecraft:log", -1), ItemLookup.empty()));
        assertTrue(copy.isEmpty());
        assertFalse(stock.isEmpty());
    }

    @Test
    public void exactTakeRespectsNbtDigestIdentity() {
        ItemStackData plain = new ItemStackData("minecraft:diamond", 0, 2, "", null, "");
        ItemStackData tagged = new ItemStackData(
            "minecraft:diamond",
            0,
            2,
            "",
            new com.google.gson.JsonObject(),
            "abc123");
        StockSnapshot stock = StockSnapshot.of(plain, tagged);
        assertEquals(1, stock.takeExact(plain, 1));
        assertEquals(2, stock.countExact(tagged));
        assertEquals(1, stock.countExact(plain));
        assertEquals(2, stock.takeExact(tagged, 5));
        assertEquals(0, stock.countExact(tagged));
    }
}
