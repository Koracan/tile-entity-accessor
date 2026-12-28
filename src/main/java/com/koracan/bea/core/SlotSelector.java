package com.koracan.bea.core;

/** Selects slots inside one container/machine: an explicit slot index (plain containers only) or a role. */
public final class SlotSelector {

    public final String handle;
    /** Explicit slot index within the owning part, or null when not specified. */
    public final Integer slot;
    /** Role filter (input/output/storage/other/all), or null for the default. */
    public final String role;

    public SlotSelector(String handle, Integer slot, String role) {
        this.handle = handle;
        this.slot = slot;
        this.role = role;
    }

    public static SlotSelector bySlot(String handle, int slot) {
        return new SlotSelector(handle, Integer.valueOf(slot), null);
    }

    public static SlotSelector byRole(String handle, String role) {
        return new SlotSelector(handle, null, role);
    }

    public static SlotSelector all(String handle) {
        return new SlotSelector(handle, null, null);
    }
}
