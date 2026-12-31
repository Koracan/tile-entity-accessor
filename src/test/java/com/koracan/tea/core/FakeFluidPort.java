package com.koracan.tea.core;

import com.koracan.tea.model.FluidPortAccess;
import com.koracan.tea.model.FluidStackData;

/** In-memory fluid port for core tests. */
final class FakeFluidPort implements FluidPortAccess {

    final String owner;
    final int index;
    String role;
    String label;
    int capacity;
    boolean canInsert = true;
    boolean canExtract = true;
    FluidStackData stack;
    int simulateFillCalls;
    int simulateDrainCalls;
    int fillCalls;
    int drainCalls;
    int applyFillLimit = Integer.MAX_VALUE;
    boolean failNextApplyFill;
    boolean failNextApplyDrain;

    FakeFluidPort(String owner, int index, String role, String label, int capacity, FluidStackData stack) {
        this.owner = owner;
        this.index = index;
        this.role = role;
        this.label = label;
        this.capacity = capacity;
        this.stack = stack;
    }

    FakeFluidPort role(String newRole) {
        this.role = newRole;
        return this;
    }

    FakeFluidPort insertable(boolean value) {
        this.canInsert = value;
        return this;
    }

    FakeFluidPort extractable(boolean value) {
        this.canExtract = value;
        return this;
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
    public FluidStackData get() {
        return stack;
    }

    @Override
    public int fill(FluidStackData fluid, boolean simulate) {
        if (simulate) simulateFillCalls++;
        else fillCalls++;
        if (!canInsert) return 0;
        if (fluid == null || fluid.amount <= 0) return 0;
        if (stack != null && !stack.sameFluid(fluid)) return 0;
        int used = stack == null ? 0 : stack.amount;
        int space = capacity - used;
        if (space <= 0) return 0;
        int accepted = Math.min(space, fluid.amount);
        if (!simulate) accepted = Math.min(accepted, applyFillLimit);
        if (!simulate && accepted > 0) {
            if (failNextApplyFill) {
                failNextApplyFill = false;
                throw new RuntimeException("fill boom");
            }
            stack = stack == null ? fluid.withAmount(accepted) : stack.withAmount(stack.amount + accepted);
        }
        return accepted;
    }

    @Override
    public FluidStackData drain(int maxAmount, boolean simulate) {
        if (simulate) simulateDrainCalls++;
        else drainCalls++;
        if (!canExtract) return null;
        if (stack == null || stack.amount <= 0 || maxAmount <= 0) return null;
        int amount = Math.min(maxAmount, stack.amount);
        if (amount <= 0) return null;
        FluidStackData out = stack.withAmount(amount);
        if (!simulate) {
            if (failNextApplyDrain) {
                failNextApplyDrain = false;
                throw new RuntimeException("drain boom");
            }
            stack = stack.amount == amount ? null : stack.withAmount(stack.amount - amount);
        }
        return out;
    }
}
