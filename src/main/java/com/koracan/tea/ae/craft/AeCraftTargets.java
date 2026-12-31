package com.koracan.tea.ae.craft;

import com.google.gson.JsonObject;
import com.koracan.tea.ae.AeResourceJson;
import com.koracan.tea.core.JsonParams;
import com.koracan.tea.model.ItemLookup;

import appeng.api.storage.data.IAEStack;

public final class AeCraftTargets {

    private AeCraftTargets() {}

    public static CraftTargetParser parser(final ItemLookup lookup) {
        return new CraftTargetParser() {

            @Override
            public CraftTarget parse(JsonObject resourceSpec, long count) {
                IAEStack<?> stack = AeResourceJson.parseStack(resourceSpec, count, "resource", lookup);
                stack.setStackSize(count);
                JsonObject resource = AeResourceJson.stackToJson(stack, false, lookup);
                if (resource == null) {
                    throw JsonParams.invalid("parameter 'resource' could not be converted to an AE resource");
                }
                return new CraftTarget(stack, resource);
            }
        };
    }
}
