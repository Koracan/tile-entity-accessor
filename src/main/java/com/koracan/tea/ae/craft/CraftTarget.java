package com.koracan.tea.ae.craft;

import com.koracan.tea.ae.ResourceStack;

public final class CraftTarget {

    public final Object payload;
    public final ResourceStack resource;

    public CraftTarget(Object payload, ResourceStack resource) {
        this.payload = payload;
        this.resource = resource;
    }
}
