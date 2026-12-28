package com.koracan.bea.model;

/** Live access to one logical fluid port/tank. Implementations are only valid on the server tick thread. */
public interface FluidPortAccess {

    /** Handle of the physical container / part that owns this fluid port. */
    String ownerHandle();

    /** Logical fluid port index within the owning container/machine view. */
    int index();

    /** One of {@link Roles}. */
    String role();

    /** Short human readable label, e.g. "input hatch 0". */
    String label();

    /** Tank capacity in mB. */
    int capacity();

    /** Whether the mod may put fluid into this port. */
    boolean canInsert();

    /** Whether the mod may take fluid out of this port. */
    boolean canExtract();

    /** Current contents or null when empty. */
    FluidStackData get();

    /**
     * Simulates or applies filling fluid into this port. Returns the amount accepted (0 when rejected/incompatible).
     * Implementations must not mutate anything when simulate is true.
     */
    int fill(FluidStackData fluid, boolean simulate);

    /**
     * Simulates or applies draining up to maxAmount from this port. Returns the drained stack or null when nothing
     * could be drained. Implementations must not mutate anything when simulate is true.
     */
    FluidStackData drain(int maxAmount, boolean simulate);
}
