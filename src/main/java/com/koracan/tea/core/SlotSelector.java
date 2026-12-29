package com.koracan.tea.core;

/** Selects slots inside one container/machine: an explicit owner part and slot index, or a role. */
public final class SlotSelector {

    public final String handle;
    /** Physical part handle from inspect.slots[].owner, or null when selecting by role only. */
    public final String owner;
    /** Explicit slot index within the owning part, or null when not specified. */
    public final Integer slot;
    /** Role filter (input/output/storage/other/all), or null for the default. */
    public final String role;

    public SlotSelector(String handle, Integer slot, String role) {
        this(handle, slot, role, null);
    }

    public SlotSelector(String handle, Integer slot, String role, String owner) {
        this.handle = handle;
        this.owner = owner;
        this.slot = slot;
        this.role = role;
    }

    public static SlotSelector bySlot(String handle, int slot) {
        return new SlotSelector(handle, Integer.valueOf(slot), null);
    }

    public static SlotSelector byOwnerSlot(String handle, String owner, int slot) {
        return new SlotSelector(handle, Integer.valueOf(slot), null, owner);
    }

    public static SlotSelector byRole(String handle, String role) {
        return new SlotSelector(handle, null, role);
    }

    public static SlotSelector all(String handle) {
        return new SlotSelector(handle, null, null);
    }
}
