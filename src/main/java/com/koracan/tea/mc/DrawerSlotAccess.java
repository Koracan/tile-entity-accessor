package com.koracan.tea.mc;

import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;

import com.jaquadro.minecraft.storagedrawers.api.storage.IDrawer;
import com.koracan.tea.model.ItemAliases;
import com.koracan.tea.model.ItemStackData;
import com.koracan.tea.model.SlotAccess;

/** Live slot view backed by a Storage Drawers drawer. Only valid on the server tick thread. */
public final class DrawerSlotAccess implements SlotAccess {

    /** An ordinary 64-stack item, used to probe a drawer's base capacity while it is empty. */
    private static final ItemStack CAPACITY_PROBE = new ItemStack(new Item(), 1, 0);

    private final IDrawer drawer;
    private final String ownerHandle;
    private final int index;
    private final String role;
    private final String label;
    private final boolean canInsert;
    private final boolean canExtract;

    public DrawerSlotAccess(IDrawer drawer, int index, String ownerHandle, String role, String label, boolean canInsert,
        boolean canExtract) {
        if (drawer == null) throw new IllegalArgumentException("drawer must not be null");
        this.drawer = drawer;
        this.index = index;
        this.ownerHandle = ownerHandle == null ? "" : ownerHandle;
        this.role = role == null ? "" : role;
        this.label = label == null ? "" : label;
        this.canInsert = canInsert;
        this.canExtract = canExtract;
    }

    private int baseCapacity() {
        int capacity = drawer.getMaxCapacity(CAPACITY_PROBE);
        if (capacity > 0) return capacity;
        int current = drawer.getMaxCapacity();
        return Math.max(0, current);
    }

    @Override
    public String ownerHandle() {
        return ownerHandle;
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
        ItemStack stored = drawer.getStoredItemPrototype();
        if (stored != null) {
            int capacity = drawer.getMaxCapacity(stored);
            if (capacity > 0) return capacity;
        }
        return baseCapacity();
    }

    @Override
    public int emptyCapacity() {
        return baseCapacity();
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
        return get(true);
    }

    @Override
    public ItemStackData get(boolean includeNbt) {
        ItemStack stored = drawer.getStoredItemPrototype();
        int count = drawer.getStoredItemCount();
        if (stored == null || count <= 0) return null;
        ItemStack stack = stored.copy();
        stack.stackSize = count;
        ItemStackData data = McItemCodec.toData(stack, includeNbt);
        return data == null || data.count <= 0 ? null : data;
    }

    @Override
    public ItemStackData peek() {
        ItemStack stored = drawer.getStoredItemPrototype();
        int count = drawer.getStoredItemCount();
        if (stored == null || count <= 0) return null;
        ItemStack stack = stored.copy();
        stack.stackSize = count;
        ItemStackData data = McItemCodec.toDataLight(stack);
        return data == null || data.count <= 0 ? null : data;
    }

    @Override
    public void set(ItemStackData stack) {
        if (stack == null || stack.count <= 0) {
            drawer.setStoredItem(null, 0);
            return;
        }
        ItemStack itemStack = McItemCodec.toStack(stack);
        if (itemStack == null) {
            throw new IllegalArgumentException(
                "Cannot resolve item '" + ItemAliases.abbreviate(stack.item) + "' into an ItemStack");
        }
        itemStack.stackSize = 1;
        drawer.setStoredItem(itemStack, stack.count);
    }
}
