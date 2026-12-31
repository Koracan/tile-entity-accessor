package com.koracan.tea.model;

public interface SlotAccess {

    String ownerHandle();

    int index();

    String role();

    String label();

    int capacity();

    default int emptyCapacity() {
        return capacity();
    }

    boolean canInsert();

    boolean canExtract();

    ItemStackData get();

    default ItemStackData get(boolean includeNbt) {
        return get();
    }

    default ItemStackData peek() {
        return get();
    }

    void set(ItemStackData stack);
}
