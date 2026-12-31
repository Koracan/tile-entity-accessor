package com.koracan.tea.ae;

import net.minecraftforge.fluids.FluidStack;

import com.google.gson.JsonObject;
import com.koracan.tea.model.FluidStackData;
import com.koracan.tea.model.ItemLookup;
import com.koracan.tea.model.ItemStackData;

import appeng.api.storage.data.IAEFluidStack;
import appeng.api.storage.data.IAEItemStack;
import appeng.api.storage.data.IAEStack;
import appeng.util.item.AEFluidStack;
import appeng.util.item.AEItemStack;

/**
 * Unified JSON views, keys, queries and spec parsing for item and fluid AE stacks. Built on the existing item/NBT
 * conversion helpers so digests match the rest of the mod (see {@link AeNbtJson}); pure logic lives in
 * {@link AeResourceViews}.
 */
public final class AeResourceJson {

    private AeResourceJson() {}

    public static JsonObject stackToJson(IAEStack<?> stack, boolean includeNbt, ItemLookup lookup) {
        if (stack == null) return null;
        if (stack.isItem()) {
            ItemStackData data = itemData(stack);
            if (data == null) return null;
            return itemToJson(data, stack.getStackSize(), includeNbt, lookup);
        }
        if (stack.isFluid()) {
            FluidStackData data = fluidData(stack);
            if (data == null) return null;
            return fluidToJson(data, stack.getStackSize());
        }
        return null;
    }

    public static JsonObject itemToJson(ItemStackData data, long count, boolean includeNbt, ItemLookup lookup) {
        return AeResourceViews.itemToJson(data, count, includeNbt, lookup);
    }

    public static JsonObject fluidToJson(FluidStackData data) {
        return AeResourceViews.fluidToJson(data);
    }

    public static JsonObject fluidToJson(FluidStackData data, long amount) {
        return AeResourceViews.fluidToJson(data, amount);
    }

    public static ItemStackData itemData(IAEStack<?> stack) {
        if (stack == null || !stack.isItem()) return null;
        try {
            if (stack instanceof IAEItemStack) {
                return AeItemConverter.fromAeItemStack((IAEItemStack) stack);
            }
            return null;
        } catch (RuntimeException e) {
            return null;
        }
    }

    public static FluidStackData fluidData(IAEStack<?> stack) {
        if (stack == null || !stack.isFluid()) return null;
        try {
            String name = null;
            String display = "";
            FluidStack forgeStack = null;
            if (stack instanceof IAEFluidStack) {
                IAEFluidStack fluidStack = (IAEFluidStack) stack;
                try {
                    forgeStack = fluidStack.getFluidStack();
                } catch (RuntimeException ignored) {
                    forgeStack = null;
                }
                if (forgeStack != null && forgeStack.getFluid() != null) {
                    name = forgeStack.getFluid()
                        .getName();
                }
                if (name == null || name.isEmpty()) {
                    net.minecraftforge.fluids.Fluid fluid = fluidStack.getFluid();
                    if (fluid != null) name = fluid.getName();
                }
            }
            if (name == null || name.isEmpty()) return null;
            try {
                String d = stack.getDisplayName();
                if (d != null) display = d;
            } catch (RuntimeException ignored) {
                display = "";
            }
            if (display.isEmpty() && forgeStack != null) {
                try {
                    String d = forgeStack.getLocalizedName();
                    if (d != null) display = d;
                } catch (RuntimeException | LinkageError ignored) {
                    // display is optional
                }
            }
            long size = stack.getStackSize();
            int amount = size <= 0 ? 0 : (size > Integer.MAX_VALUE ? Integer.MAX_VALUE : (int) size);
            return new FluidStackData(name, amount, display);
        } catch (RuntimeException e) {
            return null;
        }
    }

    public static String key(IAEStack<?> stack) {
        if (stack == null) return "";
        if (stack.isItem()) {
            ItemStackData data = itemData(stack);
            return data == null ? "" : key(data);
        }
        if (stack.isFluid()) {
            FluidStackData data = fluidData(stack);
            return data == null ? "" : key(data);
        }
        return "";
    }

    public static String key(ItemStackData stack) {
        return AeResourceViews.key(stack);
    }

    public static String key(FluidStackData fluid) {
        return AeResourceViews.key(fluid);
    }

    public static boolean matchesQuery(IAEStack<?> stack, String query, ItemLookup lookup) {
        if (query == null || query.isEmpty()) return true;
        if (stack == null) return false;
        try {
            if (stack.isItem()) {
                return matchesItemQuery(itemData(stack), query, lookup);
            }
            if (stack.isFluid()) {
                return matchesFluidQuery(fluidData(stack), query);
            }
        } catch (RuntimeException e) {
            return false;
        }
        return false;
    }

    public static boolean matchesItemQuery(ItemStackData data, String query, ItemLookup lookup) {
        return AeResourceViews.matchesItemQuery(data, query, lookup);
    }

    public static boolean matchesFluidQuery(FluidStackData data, String query) {
        return AeResourceViews.matchesFluidQuery(data, query);
    }

    public static IAEStack<?> parseStack(JsonObject spec, long defaultCount, String path, ItemLookup lookup) {
        AeResourceViews.ParsedStack parsed = AeResourceViews.parseStackSpec(spec, defaultCount, path, lookup);
        if ("item".equals(parsed.kind)) {
            IAEItemStack aeStack;
            try {
                aeStack = AEItemStack.create(parsed.itemStack);
            } catch (RuntimeException e) {
                throw com.koracan.tea.core.JsonParams
                    .invalid("item in parameter '" + path + "' is not a valid AE stack: " + e.getMessage());
            }
            if (aeStack == null) {
                throw com.koracan.tea.core.JsonParams
                    .invalid("item in parameter '" + path + "' could not be converted to an AE stack");
            }
            aeStack.setStackSize(parsed.count);
            return aeStack;
        }
        IAEFluidStack aeStack;
        try {
            aeStack = AEFluidStack.create(parsed.fluidStack);
        } catch (RuntimeException e) {
            throw com.koracan.tea.core.JsonParams
                .invalid("fluid in parameter '" + path + "' is not a valid AE stack: " + e.getMessage());
        }
        if (aeStack == null) {
            throw com.koracan.tea.core.JsonParams
                .invalid("fluid in parameter '" + path + "' could not be converted to an AE stack");
        }
        aeStack.setStackSize(parsed.count);
        return aeStack;
    }

    public static JsonObject parseKey(JsonObject key, String path, ItemLookup lookup) {
        return AeResourceViews.parseKey(key, path, lookup);
    }
}
