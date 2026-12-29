package com.koracan.tea.ae;

import appeng.api.networking.security.BaseActionSource;

/** Shared unrestricted AE action source (neither a player nor a machine). */
public final class AeSystem {

    private AeSystem() {}

    public static BaseActionSource source() {
        return new BaseActionSource();
    }
}
