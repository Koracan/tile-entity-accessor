package com.koracan.bea.ae.craft;

import com.google.gson.JsonObject;
import com.koracan.bea.ae.AeResourceJson;
import com.koracan.bea.core.JsonParams;

import appeng.api.storage.data.IAEStack;

/** Production target parser: converts a ResourceSpec into an AE stack through {@link AeResourceJson}. */
public final class AeCraftTargets {

    private AeCraftTargets() {}

    public static final CraftTargetParser DEFAULT = new CraftTargetParser() {

        @Override
        public CraftTarget parse(JsonObject resourceSpec, long count) {
            IAEStack<?> stack = AeResourceJson.parseStack(resourceSpec, count, "resource");
            // The resource spec carries identity only; the request count always wins.
            stack.setStackSize(count);
            JsonObject resource = AeResourceJson.stackToJson(stack, false);
            if (resource == null) {
                throw JsonParams.invalid("parameter 'resource' could not be converted to an AE resource");
            }
            return new CraftTarget(stack, resource);
        }
    };
}
