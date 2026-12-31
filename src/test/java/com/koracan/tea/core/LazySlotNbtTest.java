package com.koracan.tea.core;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import com.google.gson.JsonObject;
import com.koracan.tea.model.ItemLookup;
import com.koracan.tea.model.ItemStackData;
import com.koracan.tea.model.Roles;
import com.koracan.tea.model.SlotAccess;

/** Verifies that services tolerate lightweight peek()/digest-only slot views without materializing NBT JSON. */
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
        int fullGets;
        int digestGets;
        int peeks;
        int setCalls;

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
            fullGets++;
            return full;
        }

        @Override
        public ItemStackData get(boolean includeNbt) {
            if (includeNbt) return get();
            digestGets++;
            if (full == null) return null;
            if (!full.hasNbt) return full;
            return new ItemStackData(full.item, full.meta, full.count, full.display, null, full.nbtDigest, true);
        }

        @Override
        public ItemStackData peek() {
            peeks++;
            if (full == null) return null;
            if (!full.hasNbt) return full;
            return new ItemStackData(full.item, full.meta, full.count, full.display, null, "", true);
        }

        @Override
        public void set(ItemStackData stack) {
            setCalls++;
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
        assertEquals(0, source.fullGets);
        assertEquals(0, source.digestGets);
        assertEquals(0, target.fullGets);
        assertEquals(0, source.setCalls);
        assertEquals(0, target.setCalls);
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
        assertEquals(1, source.setCalls);
        assertEquals(1, target.setCalls);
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
        assertEquals(0, other.setCalls);
        assertEquals(0, other.fullGets);
        assertEquals("digest-a", same.full.nbtDigest);
        assertEquals(8, same.full.count);
        assertEquals(1, same.setCalls);
    }

    @Test
    public void searchAndInspectUseCompactDataUntilFullNbtRequested() {
        LazySlot slot = new LazySlot("c-nbt", 0, Roles.STORAGE, tagged("minecraft:coal", 10, "digest-a"));
        FakeContainer chest = new FakeContainer("c-nbt", "chest", "Chest", new com.koracan.tea.model.Pos(0, 1, 2, 3));
        chest.slots.add(slot);
        ContainerService service = new ContainerService(gatewayWith(chest), ItemLookup.empty());

        JsonObject search = service.search(TestData.json("{\"item\":\"minecraft:coal\"}"));
        JsonObject match = search.getAsJsonArray("results")
            .get(0)
            .getAsJsonObject()
            .getAsJsonArray("matches")
            .get(0)
            .getAsJsonObject();
        assertEquals(
            "digest-a",
            match.get("nbtDigest")
                .getAsString());
        assertEquals(0, slot.fullGets);

        int digestBefore = slot.digestGets;
        JsonObject compact = service.inspect("c-nbt", false);
        JsonObject compactItem = compact.getAsJsonArray("slots")
            .get(0)
            .getAsJsonObject()
            .getAsJsonObject("item");
        assertEquals(
            "digest-a",
            compactItem.get("nbtDigest")
                .getAsString());
        assertFalse(compactItem.has("nbt"));
        assertEquals(0, slot.fullGets);
        assertTrue(slot.digestGets > digestBefore);

        JsonObject full = service.inspect("c-nbt", true);
        JsonObject fullItem = full.getAsJsonArray("slots")
            .get(0)
            .getAsJsonObject()
            .getAsJsonObject("item");
        assertTrue(fullItem.has("nbt"));
        assertTrue(slot.fullGets > 0);
        assertTrue(
            fullItem.getAsJsonObject("nbt")
                .get("level")
                .getAsInt() == 3);
    }
}
