package com.koracan.bea.ae.craft;

import com.google.gson.JsonObject;

/**
 * Parsed craft request target. {@code payload} is the production AE stack (opaque to the service so unit tests can
 * use fakes); {@code resource} is the canonical ResourceStack JSON with the requested count/amount.
 */
public final class CraftTarget {

    public final Object payload;
    public final JsonObject resource;

    public CraftTarget(Object payload, JsonObject resource) {
        this.payload = payload;
        this.resource = CraftJson.copy(resource);
    }
}
