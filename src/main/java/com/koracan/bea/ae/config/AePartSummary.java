package com.koracan.bea.ae.config;

/** Lightweight list entry for one configurable AE node. */
public final class AePartSummary {

    public final AePartIdentity identity;
    public final AePartCapabilities capabilities;

    public AePartSummary(AePartIdentity identity, AePartCapabilities capabilities) {
        if (identity == null) throw new IllegalArgumentException("identity must not be null");
        if (capabilities == null) throw new IllegalArgumentException("capabilities must not be null");
        this.identity = identity;
        this.capabilities = capabilities;
    }
}
