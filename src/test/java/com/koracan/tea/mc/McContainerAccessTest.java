package com.koracan.tea.mc;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import java.util.Collections;
import java.util.List;

import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.inventory.IInventory;
import net.minecraft.item.ItemStack;

import org.junit.Test;

import com.koracan.tea.model.ContainerAccess;
import com.koracan.tea.model.Pos;
import com.koracan.tea.model.Roles;
import com.koracan.tea.model.SlotAccess;

public class McContainerAccessTest {

    /** Minimal in-memory IInventory for slot adapter tests (no Minecraft bootstrap needed). */
    static final class FakeInventory implements IInventory {

        final int size;
        final int limit;
        ItemStack[] slots;
        int setCalls;
        int markDirtyCalls;
        int lastSetIndex = -1;
        ItemStack lastSetStack;

        FakeInventory(int size, int limit) {
            this.size = size;
            this.limit = limit;
            this.slots = new ItemStack[size];
        }

        @Override
        public int getSizeInventory() {
            return size;
        }

        @Override
        public ItemStack getStackInSlot(int index) {
            return slots[index];
        }

        @Override
        public ItemStack decrStackSize(int index, int count) {
            return null;
        }

        @Override
        public ItemStack getStackInSlotOnClosing(int index) {
            return null;
        }

        @Override
        public void setInventorySlotContents(int index, ItemStack stack) {
            slots[index] = stack;
            setCalls++;
            lastSetIndex = index;
            lastSetStack = stack;
        }

        @Override
        public String getInventoryName() {
            return "Fake Inventory";
        }

        @Override
        public boolean hasCustomInventoryName() {
            return false;
        }

        @Override
        public int getInventoryStackLimit() {
            return limit;
        }

        @Override
        public void markDirty() {
            markDirtyCalls++;
        }

        @Override
        public boolean isUseableByPlayer(EntityPlayer player) {
            return true;
        }

        @Override
        public void openInventory() {}

        @Override
        public void closeInventory() {}

        @Override
        public boolean isItemValidForSlot(int index, ItemStack stack) {
            return true;
        }
    }

    @Test
    public void slotCapacityFollowsInventoryLimit64AndCurrentItem() {
        assertEquals(64, InventorySlotAccess.capacityFor(64, 0));
        assertEquals(16, InventorySlotAccess.capacityFor(16, 0));
        assertEquals(64, InventorySlotAccess.capacityFor(128, 0));
        assertEquals(64, InventorySlotAccess.capacityFor(0, 0));
        assertEquals(1, InventorySlotAccess.capacityFor(64, 1));
        assertEquals(16, InventorySlotAccess.capacityFor(16, 32));
        assertEquals(1, InventorySlotAccess.capacityFor(0, 1));
        assertEquals(8, InventorySlotAccess.capacityFor(8, 64));
    }

    @Test
    public void plainContainerAccessExposesStorageSlots() {
        FakeInventory inv = new FakeInventory(3, 16);
        Pos pos = new Pos(0, 1, 2, 3);
        String handle = McHandleRegistry.containerHandle(pos);
        ContainerAccess access = McContainerAccess.plain(handle, "chest", "Chest", pos, inv);

        assertEquals(handle, access.handle());
        assertEquals("chest", access.kind());
        assertEquals("Chest", access.name());
        assertEquals(pos, access.pos());
        assertNull(access.machine());
        assertEquals(
            1,
            access.parts()
                .size());
        assertEquals(
            handle,
            access.parts()
                .get(0).handle);
        assertEquals(
            "container",
            access.parts()
                .get(0).kind);
        assertTrue(
            access.recipeMapIds()
                .isEmpty());

        List<SlotAccess> slots = access.slots();
        assertEquals(3, slots.size());
        for (int i = 0; i < 3; i++) {
            SlotAccess slot = slots.get(i);
            assertEquals(handle, slot.ownerHandle());
            assertEquals(i, slot.index());
            assertEquals(Roles.STORAGE, slot.role());
            assertEquals("slot " + i, slot.label());
            assertEquals(16, slot.capacity());
            assertTrue(slot.canInsert());
            assertTrue(slot.canExtract());
            assertNull(slot.get());
        }
        assertEquals(
            3,
            access.slotsByRole(Roles.ALL)
                .size());
        assertEquals(
            3,
            access.slotsByRole(Roles.STORAGE)
                .size());
        assertEquals(
            3,
            access.slotsByRole(null)
                .size());
        assertEquals(
            0,
            access.slotsByRole(Roles.INPUT)
                .size());

        // Clearing a slot updates the inventory and marks it dirty.
        SlotAccess slot1 = slots.get(1);
        slot1.set(null);
        assertEquals(1, inv.setCalls);
        assertEquals(1, inv.lastSetIndex);
        assertNull(inv.lastSetStack);
        assertEquals(1, inv.markDirtyCalls);
        assertNull(slot1.get());
    }

    @Test
    public void slotSetRejectsUnresolvableItemData() {
        FakeInventory inv = new FakeInventory(1, 64);
        McContainerAccess access = (McContainerAccess) McContainerAccess
            .plain("c-0000000000000001", "container", "Fake", new Pos(0, 0, 0, 0), inv);
        SlotAccess slot = access.slots()
            .get(0);
        try {
            slot.set(new com.koracan.tea.model.ItemStackData("not:a_real_item", 0, 1, "", null, ""));
            org.junit.Assert.fail("expected IllegalArgumentException");
        } catch (IllegalArgumentException expected) {
            assertTrue(
                expected.getMessage()
                    .contains("not:a_real_item"));
        }
        assertEquals(0, inv.setCalls);
    }

    @Test
    public void containerAccessFallsBackToDefaultPartAndPreservesParts() {
        McContainerAccess empty = new McContainerAccess(
            "c-1",
            "container",
            "Thing",
            new Pos(0, 0, 0, 0),
            null,
            Collections.emptyList(),
            Collections.emptyList(),
            Collections.emptyList());
        assertEquals(
            1,
            empty.parts()
                .size());
        assertEquals(
            "c-1",
            empty.parts()
                .get(0).handle);
        assertEquals(
            "container",
            empty.parts()
                .get(0).kind);
        assertTrue(
            empty.slots()
                .isEmpty());

        List<com.koracan.tea.model.PartInfo> parts = Collections
            .singletonList(new com.koracan.tea.model.PartInfo("c-2", "Part", "hatch"));
        McContainerAccess withPart = new McContainerAccess(
            "m-1",
            "multiblock",
            "Oven",
            new Pos(0, 0, 0, 0),
            null,
            parts,
            null,
            java.util.Arrays.asList("cokeOvenRecipes"));
        assertEquals(
            1,
            withPart.parts()
                .size());
        assertEquals(
            "c-2",
            withPart.parts()
                .get(0).handle);
        assertEquals(
            1,
            withPart.recipeMapIds()
                .size());
        assertEquals(
            "cokeOvenRecipes",
            withPart.recipeMapIds()
                .get(0));
    }

    @Test
    public void itemCodecNullAndEmptyHandlingIsSafe() {
        assertNull(McItemCodec.toData(null));
        assertNull(McItemCodec.toStack(null));
        assertNull(McItemCodec.toStack(new com.koracan.tea.model.ItemStackData("", 0, 1, "", null, "")));
        assertNull(McItemCodec.toStack(new com.koracan.tea.model.ItemStackData("minecraft:stone", 0, 0, "", null, "")));
        assertNotNull(new com.koracan.tea.model.ItemStackData(null, 0, 1, null, null, null));
    }

    @Test
    public void circuitSlotReadsEmptyAndClearsThroughInventory() {
        FakeInventory inv = new FakeInventory(5, 64);
        McCircuitSlotAccess circuit = new McCircuitSlotAccess(inv, 4, "c-machine", "controller circuit");
        assertEquals("c-machine", circuit.ownerHandle());
        assertEquals(4, circuit.index());
        assertEquals("controller circuit", circuit.label());
        assertEquals(0, circuit.circuit());
        assertEquals(24, circuit.maxCircuit());

        circuit.setCircuit(0);
        assertEquals(1, inv.setCalls);
        assertEquals(4, inv.lastSetIndex);
        assertNull(inv.lastSetStack);
        assertEquals(1, inv.markDirtyCalls);

        try {
            circuit.setCircuit(25);
            org.junit.Assert.fail("expected invalid circuit");
        } catch (IllegalArgumentException expected) {
            assertTrue(
                expected.getMessage()
                    .contains("24"));
        }
        assertEquals(1, inv.setCalls);
    }
}
