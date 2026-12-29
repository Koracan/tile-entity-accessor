package com.koracan.tea.core;

import com.koracan.tea.model.ItemStackData;
import com.koracan.tea.model.SlotAccess;

/** In-memory slot for unit tests. */
final class FakeSlot implements SlotAccess {

    final String owner;
    final int index;
    String role;
    String label;
    int capacity = 64;
    boolean canInsert = true;
    boolean canExtract = true;
    ItemStackData stack;
    RuntimeException failOnSet;
    boolean failAfterWrite;
    boolean failOnce;
    private boolean failed;
    int setCalls;

    FakeSlot(String owner, int index, String role, ItemStackData stack) {
        this.owner = owner;
        this.index = index;
        this.role = role;
        this.label = role + " " + index;
        this.stack = stack;
    }

    FakeSlot capacity(int value) {
        this.capacity = value;
        return this;
    }

    FakeSlot insertable(boolean value) {
        this.canInsert = value;
        return this;
    }

    FakeSlot extractable(boolean value) {
        this.canExtract = value;
        return this;
    }

    FakeSlot label(String value) {
        this.label = value;
        return this;
    }

    FakeSlot failOnSet(RuntimeException failure) {
        this.failOnSet = failure;
        this.failAfterWrite = false;
        this.failOnce = false;
        this.failed = false;
        return this;
    }

    FakeSlot failOnceOnSet(RuntimeException failure, boolean afterWrite) {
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
