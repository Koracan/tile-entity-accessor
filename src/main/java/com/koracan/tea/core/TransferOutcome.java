package com.koracan.tea.core;

public final class TransferOutcome {

    public final TransferResult items;
    public final FluidTransferResult fluid;

    private TransferOutcome(TransferResult items, FluidTransferResult fluid) {
        this.items = items;
        this.fluid = fluid;
    }

    public static TransferOutcome items(TransferResult result) {
        return new TransferOutcome(result, null);
    }

    public static TransferOutcome fluid(FluidTransferResult result) {
        return new TransferOutcome(null, result);
    }
}
