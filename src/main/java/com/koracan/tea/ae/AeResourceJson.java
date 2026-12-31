package com.koracan.tea.ae;

import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraftforge.fluids.Fluid;
import net.minecraftforge.fluids.FluidRegistry;
import net.minecraftforge.fluids.FluidStack;

import com.koracan.tea.TeaMod;
import com.koracan.tea.mc.NbtJson;
import com.koracan.tea.model.ErrorCodes;
import com.koracan.tea.model.FluidStackData;
import com.koracan.tea.model.ItemLookup;
import com.koracan.tea.model.ItemStackData;

import appeng.api.storage.data.IAEFluidStack;
import appeng.api.storage.data.IAEItemStack;
import appeng.api.storage.data.IAEStack;
import appeng.util.item.AEFluidStack;
import appeng.util.item.AEItemStack;

public final class AeResourceJson {

    private AeResourceJson() {}

    public static ResourceStack toResourceStack(IAEStack<?> stack, boolean includeNbt, ItemLookup lookup) {
        if (stack == null) return null;
        long count;
        try {
            count = stack.getStackSize();
        } catch (RuntimeException e) {
            return null;
        }
        if (count <= 0L) return null;
        if (stack.isItem()) {
            ItemStackData data = itemData(stack);
            return data == null ? null : ResourceStack.from(data, count);
        }
        if (stack.isFluid()) {
            FluidStackData data = fluidData(stack);
            return data == null ? null : ResourceStack.from(data, count);
        }
        return null;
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
                } catch (RuntimeException e) {
                    TeaMod.LOG.debug("ae resource: failed to read fluid stack of " + stack, e);
                    forgeStack = null;
                }
                if (forgeStack != null && forgeStack.getFluid() != null) {
                    name = forgeStack.getFluid()
                        .getName();
                }
                if (name == null || name.isEmpty()) {
                    Fluid fluid = fluidStack.getFluid();
                    if (fluid != null) name = fluid.getName();
                }
            }
            if (name == null || name.isEmpty()) return null;
            try {
                String d = stack.getDisplayName();
                if (d != null) display = d;
            } catch (RuntimeException e) {
                TeaMod.LOG.debug("ae resource: failed to read fluid display name of " + name, e);
                display = "";
            }
            if (display.isEmpty() && forgeStack != null) {
                try {
                    String d = forgeStack.getLocalizedName();
                    if (d != null) display = d;
                } catch (RuntimeException | LinkageError e) {
                    TeaMod.LOG.debug("ae resource: failed to read localized fluid name of " + name, e);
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

    public static IAEStack<?> toAeStack(ResourceStack stack, String path) {
        String p = path == null || path.isEmpty() ? "resource" : path;
        if (stack == null || stack.count <= 0) {
            throw ErrorCodes.invalidParams("parameter '" + p + "' must be a positive resource stack");
        }
        if (stack.isItem()) {
            Object obj;
            try {
                obj = Item.itemRegistry == null ? null : Item.itemRegistry.getObject(stack.item.registryName());
            } catch (RuntimeException e) {
                obj = null;
            }
            if (!(obj instanceof Item)) {
                throw ErrorCodes
                    .invalidParams("unknown item '" + stack.item.externalId() + "' in parameter '" + p + ".item'");
            }
            ItemStack mcStack = new ItemStack((Item) obj, 1, Math.max(0, stack.meta));
            if (stack.nbt != null) {
                try {
                    NBTTagCompound tag = NbtJson.toNbt(stack.nbt);
                    mcStack.setTagCompound(tag);
                } catch (RuntimeException e) {
                    throw ErrorCodes
                        .invalidParams("parameter '" + p + ".nbt' is not valid typed NBT JSON: " + e.getMessage());
                }
            }
            IAEItemStack aeStack;
            try {
                aeStack = AEItemStack.create(mcStack);
            } catch (RuntimeException e) {
                throw ErrorCodes
                    .invalidParams("item in parameter '" + p + "' is not a valid AE stack: " + e.getMessage());
            }
            if (aeStack == null) {
                throw ErrorCodes.invalidParams("item in parameter '" + p + "' could not be converted to an AE stack");
            }
            aeStack.setStackSize(stack.count);
            return aeStack;
        }
        if (stack.isFluid()) {
            Fluid fluid;
            try {
                fluid = FluidRegistry.getFluid(stack.fluid);
            } catch (RuntimeException | LinkageError e) {
                fluid = null;
            }
            if (fluid == null) {
                throw ErrorCodes.invalidParams("unknown fluid '" + stack.fluid + "' in parameter '" + p + ".fluid'");
            }
            IAEFluidStack aeStack;
            try {
                aeStack = AEFluidStack.create(new FluidStack(fluid, 1));
            } catch (RuntimeException e) {
                throw ErrorCodes
                    .invalidParams("fluid in parameter '" + p + "' is not a valid AE stack: " + e.getMessage());
            }
            if (aeStack == null) {
                throw ErrorCodes.invalidParams("fluid in parameter '" + p + "' could not be converted to an AE stack");
            }
            aeStack.setStackSize(stack.count);
            return aeStack;
        }
        throw ErrorCodes.invalidParams("unsupported resource kind in parameter '" + p + "'");
    }
}
