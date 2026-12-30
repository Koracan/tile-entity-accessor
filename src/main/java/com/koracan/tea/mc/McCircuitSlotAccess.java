package com.koracan.tea.mc;

import net.minecraft.inventory.IInventory;
import net.minecraft.item.ItemStack;

import com.koracan.tea.model.CircuitSlotAccess;

import gregtech.api.util.GTUtility;
import gregtech.common.items.ItemIntegratedCircuit;

/** Live virtual configuration circuit slot backed by a GT machine/part inventory. Tick thread only. */
final class McCircuitSlotAccess implements CircuitSlotAccess {

    private final IInventory inventory;
    private final int index;
    private final String ownerHandle;
    private final String label;

    McCircuitSlotAccess(IInventory inventory, int index, String ownerHandle, String label) {
        if (inventory == null) throw new IllegalArgumentException("inventory must not be null");
        this.inventory = inventory;
        this.index = index;
        this.ownerHandle = ownerHandle == null ? "" : ownerHandle;
        this.label = label == null ? "" : label;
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
    public String label() {
        return label;
    }

    @Override
    public int maxCircuit() {
        return ItemIntegratedCircuit.MAX_CIRCUIT_NUMBER;
    }

    @Override
    public int circuit() {
        ItemStack stack = inventory.getStackInSlot(index);
        if (stack == null || !(stack.getItem() instanceof ItemIntegratedCircuit)) return NO_CIRCUIT;
        int damage = stack.getItemDamage();
        return damage >= 1 && damage <= maxCircuit() ? damage : NO_CIRCUIT;
    }

    @Override
    public void setCircuit(int circuit) {
        if (circuit < NO_CIRCUIT || circuit > maxCircuit()) {
            throw new IllegalArgumentException("circuit must be between " + NO_CIRCUIT + " and " + maxCircuit());
        }
        ItemStack stack = circuit == NO_CIRCUIT ? null : GTUtility.getIntegratedCircuit(circuit);
        inventory.setInventorySlotContents(index, stack);
        inventory.markDirty();
    }
}
