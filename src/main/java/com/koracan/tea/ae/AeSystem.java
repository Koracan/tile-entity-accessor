package com.koracan.tea.ae;

import appeng.api.networking.security.BaseActionSource;

public final class AeSystem {

    private AeSystem() {}

    public static BaseActionSource source() {
        return new BaseActionSource();
    }
}
