package com.koracan.bea.ae.storage;

import com.koracan.bea.model.ItemStackData;
import com.koracan.bea.model.SlotAccess;

/** In-memory item slot with failure injection. */
final class FakeWorldSlot implements SlotAccess {

    final String owner;
    final int index;
    String role;
    String label;
    int capacity;
    boolean canInsert = true;
    boolean canExtract = true;
    ItemStackData stack;
    RuntimeException failOnSet;
    boolean failAfterWrite;
    boolean failOnce;
    private boolean failed;
    int setCalls;

    FakeWorldSlot(String owner, int index, String role, int capacity, ItemStackData stack) {
        this.owner = owner;
        this.index = index;
        this.role = role;
        this.label = role + " " + index;
        this.capacity = capacity;
        this.stack = stack;
    }

    FakeWorldSlot insertable(boolean value) {
        this.canInsert = value;
        return this;
    }

    FakeWorldSlot extractable(boolean value) {
        this.canExtract = value;
        return this;
    }

    FakeWorldSlot failOnSet(RuntimeException failure, boolean afterWrite) {
        this.failOnSet = failure;
        this.failAfterWrite = afterWrite;
        this.failOnce = false;
        this.failed = false;
        return this;
    }

    FakeWorldSlot failOnceOnSet(RuntimeException failure, boolean afterWrite) {
        this.failOnSet = failure;
        this.failAfterWrite = afterWrite;
        this.failOnce = true;
        this.failed = false;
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
    public ItemStackData get() {
        return stack;
    }

    @Override
    public void set(ItemStackData value) {
        setCalls++;
        if (failOnSet != null && (!failOnce || !failed)) {
            failed = true;
            if (failAfterWrite) this.stack = value;
            throw failOnSet;
        }
        this.stack = value;
    }
}
