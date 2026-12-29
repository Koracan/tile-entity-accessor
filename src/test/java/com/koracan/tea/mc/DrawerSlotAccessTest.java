package com.koracan.tea.mc;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;

import org.junit.Test;

import com.jaquadro.minecraft.storagedrawers.api.inventory.IDrawerInventory;
import com.jaquadro.minecraft.storagedrawers.api.storage.IDrawer;
import com.jaquadro.minecraft.storagedrawers.api.storage.IDrawerGroup;
import com.koracan.tea.model.ContainerAccess;
import com.koracan.tea.model.ItemStackData;
import com.koracan.tea.model.Pos;
import com.koracan.tea.model.Roles;
import com.koracan.tea.model.SlotAccess;

public class DrawerSlotAccessTest {

    static final class TestItem extends Item {

        TestItem(int maxStackSize) {
            setMaxStackSize(maxStackSize);
        }
    }

    static final class FakeDrawer implements IDrawer {

        final int stacks;
        ItemStack proto;
        int count;

        FakeDrawer(int stacks) {
            this.stacks = stacks;
        }

        void store(ItemStack stack, int amount) {
            proto = stack == null ? null : stack.copy();
            if (proto != null) proto.stackSize = 1;
            count = stack == null ? 0 : Math.min(amount, getMaxCapacity(proto));
        }

        @Override
        public ItemStack getStoredItemPrototype() {
            return proto;
        }

        @Override
        public ItemStack getStoredItemCopy() {
            if (proto == null) return null;
            ItemStack copy = proto.copy();
            copy.stackSize = count;
            return copy;
        }

        @Override
        public void setStoredItem(ItemStack stack, int amount) {
            store(stack, amount);
        }

        @Override
        public IDrawer setStoredItemRedir(ItemStack stack, int amount) {
            store(stack, amount);
            return this;
        }

        @Override
        public int getStoredItemCount() {
            return count;
        }

        @Override
        public void setStoredItemCount(int amount) {
            count = Math.max(0, Math.min(amount, getMaxCapacity()));
        }

        @Override
        public int getMaxCapacity() {
            return proto == null ? 0 : getMaxCapacity(proto);
        }

        @Override
        public int getMaxCapacity(ItemStack stack) {
            if (stack == null || stack.getItem() == null) return 0;
            return stack.getItem()
                .getItemStackLimit(stack) * stacks;
        }

        @Override
        public int getRemainingCapacity() {
            return Math.max(0, getMaxCapacity() - count);
        }

        @Override
        public int getStoredItemStackSize() {
            return proto == null ? 0
                : proto.getItem()
                    .getItemStackLimit(proto);
        }

        @Override
        public boolean canItemBeStored(ItemStack stack) {
            return proto == null || ItemStack.areItemStacksEqual(proto, stack);
        }

        @Override
        public boolean canItemBeExtracted(ItemStack stack) {
            return canItemBeStored(stack);
        }

        @Override
        public boolean isEmpty() {
            return proto == null;
        }

        @Override
        public Object getExtendedData(String key) {
            return null;
        }

        @Override
        public void setExtendedData(String key, Object data) {}

        @Override
        public void writeToNBT(NBTTagCompound tag) {}

        @Override
        public void readFromNBT(NBTTagCompound tag) {}
    }

    static final class FakeGroup implements IDrawerGroup {

        final List<IDrawer> drawers;
        final boolean[] enabled;

        FakeGroup(IDrawer... drawers) {
            this.drawers = new ArrayList<IDrawer>(Arrays.asList(drawers));
            this.enabled = new boolean[drawers.length];
            Arrays.fill(this.enabled, true);
        }

        @Override
        public int getDrawerCount() {
            return drawers.size();
        }

        @Override
        public IDrawer getDrawer(int slot) {
            return slot < 0 || slot >= drawers.size() ? null : drawers.get(slot);
        }

        @Override
        public boolean isDrawerEnabled(int slot) {
            return slot >= 0 && slot < enabled.length && enabled[slot];
        }

        @Override
        public IDrawerInventory getDrawerInventory() {
            return null;
        }

        @Override
        public boolean markDirtyIfNeeded() {
            return false;
        }
    }

    @Test
    public void drawerSlotReportsUpgradedCapacityAndCountAbove64() {
        FakeDrawer drawer = new FakeDrawer(512);
        drawer.store(new ItemStack(new TestItem(64), 1, 0), 500);
        SlotAccess slot = new DrawerSlotAccess(drawer, 0, "c-1", Roles.STORAGE, "slot 0", true, true);

        assertEquals(32768, slot.capacity());
        assertEquals(32768, slot.emptyCapacity());
        ItemStackData data = slot.get();
        assertNotNull(data);
        assertEquals(500, data.count);
    }

    @Test
    public void drawerSlotCapacityUsesStoredItemStackLimitWhenOccupied() {
        FakeDrawer drawer = new FakeDrawer(512);
        drawer.store(new ItemStack(new TestItem(16), 1, 0), 100);
        SlotAccess slot = new DrawerSlotAccess(drawer, 0, "c-1", Roles.STORAGE, "slot 0", true, true);

        assertEquals(8192, slot.capacity());
        assertEquals(32768, slot.emptyCapacity());
        assertEquals(100, slot.get().count);
    }

    @Test
    public void drawerSlotEmptyDrawerUsesBaseCapacity() {
        SlotAccess slot = new DrawerSlotAccess(new FakeDrawer(512), 0, "c-1", Roles.STORAGE, "slot 0", true, true);
        assertEquals(32768, slot.capacity());
        assertNull(slot.get());
    }

    @Test
    public void drawerSlotClearsDrawer() {
        FakeDrawer drawer = new FakeDrawer(512);
        drawer.store(new ItemStack(new TestItem(64), 1, 0), 500);
        SlotAccess slot = new DrawerSlotAccess(drawer, 0, "c-1", Roles.STORAGE, "slot 0", true, true);
        slot.set(null);
        assertNull(slot.get());
        assertEquals(0, drawer.getStoredItemCount());
    }

    @Test
    public void drawerSlotSetRejectsUnresolvableItemData() {
        FakeDrawer drawer = new FakeDrawer(512);
        SlotAccess slot = new DrawerSlotAccess(drawer, 0, "c-1", Roles.STORAGE, "slot 0", true, true);
        try {
            slot.set(new ItemStackData("not:a_real_item", 0, 128, "", null, ""));
            fail("expected IllegalArgumentException");
        } catch (IllegalArgumentException expected) {
            assertTrue(
                expected.getMessage()
                    .contains("not:a_real_item"));
        }
    }

    @Test
    public void buildDrawersSkipsDisabledAndMissingDrawersButKeepsIndexes() {
        FakeDrawer first = new FakeDrawer(512);
        FakeDrawer second = new FakeDrawer(512);
        FakeDrawer third = new FakeDrawer(512);
        FakeGroup group = new FakeGroup(first, second, third, null);
        group.enabled[1] = false;
        Pos pos = new Pos(0, 1, 2, 3);
        String handle = McHandleRegistry.containerHandle(pos);
        ContainerAccess access = McContainerAccess.drawers(handle, "container", "Drawers", pos, group);

        assertEquals(
            2,
            access.slots()
                .size());
        assertEquals(
            0,
            access.slots()
                .get(0)
                .index());
        assertEquals(
            2,
            access.slots()
                .get(1)
                .index());
        assertEquals(
            Roles.STORAGE,
            access.slots()
                .get(0)
                .role());
    }
}
