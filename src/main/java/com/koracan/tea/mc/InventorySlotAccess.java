package com.koracan.tea.mc;

import net.minecraft.inventory.IInventory;
import net.minecraft.item.ItemStack;

import com.koracan.tea.model.ItemAliases;
import com.koracan.tea.model.ItemStackData;
import com.koracan.tea.model.SlotAccess;

/** Live slot view backed by an {@link IInventory}. Only valid on the server tick thread. */
public final class InventorySlotAccess implements SlotAccess {

    private final IInventory inventory;
    private final int index;
    private final String ownerHandle;
    private final String role;
    private final String label;
    private final boolean canInsert;
    private final boolean canExtract;

    public InventorySlotAccess(IInventory inventory, int index, String ownerHandle, String role, String label,
        boolean canInsert, boolean canExtract) {
        if (inventory == null) throw new IllegalArgumentException("inventory must not be null");
        this.inventory = inventory;
        this.index = index;
        this.ownerHandle = ownerHandle == null ? "" : ownerHandle;
        this.role = role == null ? "" : role;
        this.label = label == null ? "" : label;
        this.canInsert = canInsert;
        this.canExtract = canExtract;
    }

    /**
     * Slot capacity: min(inventory stack limit, 64, occupied item max stack size). An empty slot uses the 64 default
     * cap (or the inventory limit if smaller).
     */
    public static int capacityFor(int inventoryLimit, int currentMaxStackSize) {
        int limit = inventoryLimit > 0 ? Math.min(inventoryLimit, 64) : 64;
        if (currentMaxStackSize > 0) limit = Math.min(limit, currentMaxStackSize);
        return Math.max(1, limit);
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
        ItemStack current = inventory.getStackInSlot(index);
        int max = current == null ? 0 : current.getMaxStackSize();
        return capacityFor(inventory.getInventoryStackLimit(), max);
    }

    @Override
    public int emptyCapacity() {
        return capacityFor(inventory.getInventoryStackLimit(), 0);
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
        return McItemCodec.toData(inventory.getStackInSlot(index));
    }

    @Override
    public ItemStackData get(boolean includeNbt) {
        return McItemCodec.toData(inventory.getStackInSlot(index), includeNbt);
    }

    @Override
    public ItemStackData peek() {
        return McItemCodec.toDataLight(inventory.getStackInSlot(index));
    }

    @Override
    public void set(ItemStackData stack) {
        ItemStack itemStack = null;
        if (stack != null) {
            itemStack = McItemCodec.toStack(stack);
            if (itemStack == null) {
                throw new IllegalArgumentException(
                    "Cannot resolve item '" + ItemAliases.abbreviate(stack.item) + "' into an ItemStack");
            }
        }
        inventory.setInventorySlotContents(index, itemStack);
        inventory.markDirty();
    }
}
