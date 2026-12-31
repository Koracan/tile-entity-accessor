package com.koracan.tea.model;

public interface FluidPortAccess {

    String ownerHandle();

    int index();

    String role();

    String label();

    int capacity();

    boolean canInsert();

    boolean canExtract();

    FluidStackData get();

    int fill(FluidStackData fluid, boolean simulate);

    FluidStackData drain(int maxAmount, boolean simulate);
}
