package com.koracan.tea.core;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;
import com.koracan.tea.model.ItemLookup;
import com.koracan.tea.model.ItemStackData;
import com.koracan.tea.model.Roles;
import com.koracan.tea.model.SlotAccess;

public class LazySlotNbtTest {

    private static ItemStackData tagged(String item, int count, String digest) {
        return TestData.nbtStack(item, count, "Special", digest);
    }

    private static final class LazySlot implements SlotAccess {

        final String owner;
        final int index;
        final String role;
        String label = "slot";
        int capacity = 64;
        boolean canInsert = true;
        boolean canExtract = true;
        ItemStackData full;

        LazySlot(String owner, int index, String role, ItemStackData full) {
            this.owner = owner;
            this.index = index;
            this.role = role;
            this.full = full;
        }

        @Override
        public String ownerHandle() {
            return owner;
        }

        @Override
        public int index() {
            return index;
        }

        @Override
        public String role() {
            return role;
        }

        @Override
        public String label() {
            return label;
        }

        @Override
        public int capacity() {
            return capacity;
        }

        @Override
        public boolean canInsert() {
            return canInsert;
        }

        @Override
        public boolean canExtract() {
            return canExtract;
        }

        @Override
        public ItemStackData get() {
            return full;
        }

        @Override
        public ItemStackData get(boolean includeNbt) {
            if (includeNbt) return get();
            if (full == null) return null;
            if (!full.hasNbt) return full;
            return new ItemStackData(full.item, full.meta, full.count, full.display, null, full.nbtDigest, true);
        }

        @Override
        public ItemStackData peek() {
            if (full == null) return null;
            if (!full.hasNbt) return full;
            return new ItemStackData(full.item, full.meta, full.count, full.display, null, "", true);
        }

        @Override
        public void set(ItemStackData stack) {
            if (stack != null && stack.hasNbt && stack.nbt == null) {
                throw new AssertionError("lost NBT JSON while writing tagged stack");
            }
            full = stack;
        }
    }

    private static FakeWorldGateway gatewayWith(FakeContainer... containers) {
        FakeWorldGateway gw = new FakeWorldGateway();
        for (FakeContainer c : containers) gw.add(c);
        return gw;
    }

    @Test
    public void transferSkipsUnmatchedTaggedSlotsWithoutNbtConversion() {
        LazySlot source = new LazySlot("c-src", 0, Roles.STORAGE, tagged("minecraft:coal", 10, "digest-a"));
        LazySlot target = new LazySlot("c-dst", 0, Roles.STORAGE, null);
        FakeContainer src = new FakeContainer("c-src", "chest", "Chest", new com.koracan.tea.model.Pos(0, 0, 64, 0));
        src.slots.add(source);
        FakeContainer dst = new FakeContainer("c-dst", "chest", "Chest", new com.koracan.tea.model.Pos(0, 1, 64, 0));
        dst.slots.add(target);
        TransferResult result = new TransferService(gatewayWith(src, dst), ItemLookup.empty())
            .transfer(SlotSelector.all("c-src"), SlotSelector.all("c-dst"), "minecraft:diamond", 64, false);
        assertEquals(0, result.moved);
        assertNotNull(source.full);
        assertEquals(10, source.full.count);
        assertEquals("digest-a", source.full.nbtDigest);
        assertNull(target.full);
    }

    @Test
    public void transferWritesFullTaggedDataAndPreservesNbt() {
        LazySlot source = new LazySlot("c-src", 0, Roles.STORAGE, tagged("minecraft:coal", 10, "digest-a"));
        LazySlot target = new LazySlot("c-dst", 0, Roles.STORAGE, null);
        FakeContainer src = new FakeContainer("c-src", "chest", "Chest", new com.koracan.tea.model.Pos(0, 0, 64, 0));
        src.slots.add(source);
        FakeContainer dst = new FakeContainer("c-dst", "chest", "Chest", new com.koracan.tea.model.Pos(0, 1, 64, 0));
        dst.slots.add(target);
        TransferResult result = new TransferService(gatewayWith(src, dst), ItemLookup.empty())
            .transfer(SlotSelector.all("c-src"), SlotSelector.all("c-dst"), "minecraft:coal", 4, false);
        assertEquals(4, result.moved);
        assertNotNull(source.full);
        assertEquals(6, source.full.count);
        assertNotNull(source.full.nbt);
        assertEquals("digest-a", source.full.nbtDigest);
        assertNotNull(target.full);
        assertEquals(4, target.full.count);
        assertNotNull(target.full.nbt);
        assertEquals("digest-a", target.full.nbtDigest);
    }

    @Test
    public void transferDistinguishesNbtIdentitiesWithLightweightSlots() {
        LazySlot source = new LazySlot("c-src", 0, Roles.STORAGE, tagged("minecraft:coal", 5, "digest-a"));
        LazySlot other = new LazySlot("c-dst", 0, Roles.STORAGE, tagged("minecraft:coal", 4, "digest-b"));
        LazySlot same = new LazySlot("c-dst", 1, Roles.STORAGE, tagged("minecraft:coal", 3, "digest-a"));
        FakeContainer src = new FakeContainer("c-src", "chest", "Chest", new com.koracan.tea.model.Pos(0, 0, 64, 0));
        src.slots.add(source);
        FakeContainer dst = new FakeContainer("c-dst", "chest", "Chest", new com.koracan.tea.model.Pos(0, 1, 64, 0));
        dst.slots.add(other);
        dst.slots.add(same);
        TransferResult result = new TransferService(gatewayWith(src, dst), ItemLookup.empty())
            .transfer(SlotSelector.all("c-src"), SlotSelector.all("c-dst"), "minecraft:coal", 5, false);
        assertEquals(5, result.moved);
        assertNull(source.full);
        assertEquals("digest-b", other.full.nbtDigest);
        assertEquals(4, other.full.count);
        assertEquals("digest-a", same.full.nbtDigest);
        assertEquals(8, same.full.count);
    }

    @Test
    public void searchAndInspectUseCompactDataUntilFullNbtRequested() {
        LazySlot slot = new LazySlot("c-nbt", 0, Roles.STORAGE, tagged("minecraft:coal", 10, "digest-a"));
        FakeContainer chest = new FakeContainer("c-nbt", "chest", "Chest", new com.koracan.tea.model.Pos(0, 1, 2, 3));
        chest.slots.add(slot);
        ContainerApi service = new ContainerApi(gatewayWith(chest), ItemLookup.empty());

        JsonObject search = service.search(TestData.json("{\"item\":\"minecraft:coal\"}"));
        JsonPrimitive match = search.getAsJsonArray("results")
            .get(0)
            .getAsJsonObject()
            .getAsJsonArray("matches")
            .get(0)
            .getAsJsonPrimitive();
        assertEquals("minecraft:coal*10!digest-a", match.getAsString());
        JsonObject compact = service.inspect(TestData.json("{\"handle\":\"c-nbt\"}"));
        JsonObject compactSlot = compact.getAsJsonArray("slots")
            .get(0)
            .getAsJsonObject();
        assertEquals(
            "minecraft:coal*10!digest-a",
            compactSlot.get("item")
                .getAsString());
        assertFalse(compact.has("nbt"));
        assertEquals(
            "{\"minecraft:coal\":\"Special\"}",
            compact.getAsJsonObject("names")
                .toString());

        JsonObject full = service.inspect(TestData.json("{\"handle\":\"c-nbt\",\"nbt\":true}"));
        JsonObject fullSlot = full.getAsJsonArray("slots")
            .get(0)
            .getAsJsonObject();
        assertTrue(full.has("nbt"));
        assertEquals(
            "minecraft:coal*10!digest-a",
            fullSlot.get("item")
                .getAsString());
        assertFalse(fullSlot.has("nbt"));
        assertTrue(
            full.getAsJsonObject("nbt")
                .getAsJsonObject("minecraft:coal!digest-a")
                .get("level")
                .getAsInt() == 3);
    }
}
