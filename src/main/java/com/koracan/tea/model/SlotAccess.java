package com.koracan.tea.model;

/** Live access to one item slot. Implementations are only valid on the server tick thread. */
public interface SlotAccess {

    /** Handle of the physical container / part that owns this slot. */
    String ownerHandle();

    /** Slot index inside the owning container. */
    int index();

    /** One of {@link Roles}. */
    String role();

    /** Short human readable label, e.g. "input bus slot 0". */
    String label();

    /** Maximum stack size for this slot. */
    int capacity();

    /** Maximum stack size for this slot when it is empty (for example after removing its current item). */
    default int emptyCapacity() {
        return capacity();
    }

    /** Whether the mod may put items into this slot. */
    boolean canInsert();

    /** Whether the mod may take items out of this slot. */
    boolean canExtract();

    /** Current contents or null. */
    ItemStackData get();

    /**
     * Current contents, optionally without materializing the full NBT JSON tree. When {@code includeNbt} is false an
     * implementation may still include the NBT digest for tagged stacks; default implementations return {@link #get()}.
     */
    default ItemStackData get(boolean includeNbt) {
        return get();
    }

    /**
     * Cheap metadata for filtering/matching: item, meta, count and display, with NBT intentionally left unresolved.
     * Check {@link ItemStackData#hasNbt} / {@link ItemStackData#hasNbtIdentity()} before relying on digest identity.
     */
    default ItemStackData peek() {
        return get();
    }

    /** Set contents, null clears. Callers must have checked capacity / canInsert / canExtract. */
    void set(ItemStackData stack);
}
