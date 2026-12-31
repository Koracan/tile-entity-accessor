package com.koracan.tea.ae.craft;

import com.koracan.tea.ae.AeResourceJson;
import com.koracan.tea.ae.ResourceStack;
import com.koracan.tea.model.ErrorCodes;
import com.koracan.tea.model.ItemLookup;

import appeng.api.storage.data.IAEStack;

public final class AeCraftTargets {

    private AeCraftTargets() {}

    public static CraftTargetParser parser(final ItemLookup lookup) {
        return new CraftTargetParser() {

            @Override
            public CraftTarget parse(ResourceStack resource, long count) {
                if (resource == null) {
                    throw ErrorCodes.invalidParams("parameter 'resource' could not be parsed");
                }
                ResourceStack targetResource = resource.withCount(count);
                IAEStack<?> stack = AeResourceJson.toAeStack(targetResource, "resource");
                stack.setStackSize(count);
                return new CraftTarget(stack, targetResource);
            }
        };
    }
}
