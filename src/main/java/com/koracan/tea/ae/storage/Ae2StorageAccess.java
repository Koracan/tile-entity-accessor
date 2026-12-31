package com.koracan.tea.ae.storage;

import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraftforge.fluids.Fluid;
import net.minecraftforge.fluids.FluidRegistry;
import net.minecraftforge.fluids.FluidStack;

import com.koracan.tea.ae.AeNetworkIndex;
import com.koracan.tea.ae.AeResourceJson;
import com.koracan.tea.ae.AeStoredResource;
import com.koracan.tea.ae.AeSystem;
import com.koracan.tea.ae.ResourceRef;
import com.koracan.tea.mc.NbtJson;
import com.koracan.tea.model.ErrorCodes;
import com.koracan.tea.model.FluidStackData;
import com.koracan.tea.model.ItemStackData;
import com.koracan.tea.model.TeaException;

import appeng.api.config.Actionable;
import appeng.api.networking.IGrid;
import appeng.api.networking.security.BaseActionSource;
import appeng.api.networking.storage.IStorageGrid;
import appeng.api.storage.IMEInventory;
import appeng.api.storage.IMEMonitor;
import appeng.api.storage.data.IAEFluidStack;
import appeng.api.storage.data.IAEItemStack;
import appeng.api.storage.data.IAEStack;
import appeng.api.storage.data.IAEStackType;
import appeng.api.storage.data.IItemList;
import appeng.util.item.AEFluidStack;
import appeng.util.item.AEFluidStackType;
import appeng.util.item.AEItemStack;
import appeng.util.item.AEItemStackType;

/**
 * AE2 adapter for {@link AeStorageAccess}: reads and mutates the item/fluid storage monitors of a network through
 * AE's own {@link IMEInventory} SIMULATE/MODULATE API with the unrestricted system action source. Never touches cell
 * NBT directly.
 */
public final class Ae2StorageAccess implements AeStorageAccess {

    private final AeNetworkIndex index;

    public Ae2StorageAccess(AeNetworkIndex index) {
        if (index == null) throw new IllegalArgumentException("index must not be null");
        this.index = index;
    }

    @Override
    public void checkNetwork(String networkHandle) {
        index.resolveGrid(networkHandle);
    }

    @Override
    public AeStoredResource simulateExtract(String networkHandle, ResourceRef key, long maxAmount) {
        if (key == null || (!key.isItem() && !key.isFluid())) return null;
        if (maxAmount <= 0L) return null;
        IGrid grid = index.resolveGrid(networkHandle);
        IMEMonitor<?> monitor = monitorFor(grid, key.isItem() ? "item" : "fluid");
        if (monitor == null) return null;
        IAEStack<?> stored = findStored(monitor, key);
        if (stored == null) stored = constructForKey(key);
        if (stored == null) return null;
        IAEStack<?> request = stored.copy();
        request.setStackSize(maxAmount);
        IAEStack<?> simulated = extract(monitor, request, Actionable.SIMULATE);
        if (simulated == null || simulated.getStackSize() <= 0) return null;
        long amount = Math.min(simulated.getStackSize(), maxAmount);
        return toStored(simulated, amount, key.isItem() ? "item" : "fluid");
    }

    @Override
    public AeStoredResource extract(String networkHandle, AeStoredResource stack, long amount) {
        if (stack == null || amount <= 0L) return null;
        IGrid grid = index.resolveGrid(networkHandle);
        String kind = stack.isItem() ? "item" : (stack.isFluid() ? "fluid" : null);
        if (kind == null) return null;
        IMEMonitor<?> monitor = monitorFor(grid, kind);
        if (monitor == null) return null;
        IAEStack<?> request = toAeStack(stack, amount);
        IAEStack<?> extracted = extract(monitor, request, Actionable.MODULATE);
        if (extracted == null || extracted.getStackSize() <= 0) return null;
        long actual = Math.min(extracted.getStackSize(), amount);
        return toStored(extracted, actual, kind);
    }

    @Override
    public long simulateInject(String networkHandle, AeStoredResource stack, long amount) {
        if (stack == null || amount <= 0L) return 0L;
        IGrid grid = index.resolveGrid(networkHandle);
        String kind = stack.isItem() ? "item" : (stack.isFluid() ? "fluid" : null);
        if (kind == null) return 0L;
        IMEMonitor<?> monitor = monitorFor(grid, kind);
        if (monitor == null) return 0L;
        return inject(monitor, toAeStack(stack, amount), amount, Actionable.SIMULATE);
    }

    @Override
    public long inject(String networkHandle, AeStoredResource stack, long amount) {
        if (stack == null || amount <= 0L) return 0L;
        IGrid grid = index.resolveGrid(networkHandle);
        String kind = stack.isItem() ? "item" : (stack.isFluid() ? "fluid" : null);
        if (kind == null) return 0L;
        IMEMonitor<?> monitor = monitorFor(grid, kind);
        if (monitor == null) return 0L;
        return inject(monitor, toAeStack(stack, amount), amount, Actionable.MODULATE);
    }

    private static IMEMonitor<?> monitorFor(IGrid grid, String kind) {
        IStorageGrid storage;
        try {
            storage = grid.getCache(IStorageGrid.class);
        } catch (RuntimeException ex) {
            storage = null;
        }
        if (storage == null) return null;
        IAEStackType<?> type = "item".equals(kind) ? AEItemStackType.ITEM_STACK_TYPE
            : AEFluidStackType.FLUID_STACK_TYPE;
        try {
            return storage.getMEMonitor(type);
        } catch (RuntimeException ex) {
            return null;
        }
    }

    private static IAEStack<?> findStored(IMEMonitor<?> monitor, ResourceRef key) {
        IItemList<?> list;
        try {
            list = monitor.getStorageList();
        } catch (RuntimeException ex) {
            return null;
        }
        if (list == null) return null;
        IAEStack<?> fallback = null;
        for (Object obj : list) {
            if (!(obj instanceof IAEStack)) continue;
            IAEStack<?> stack = (IAEStack<?>) obj;
            if (key.isItem() != stack.isItem()) continue;
            if (!matchesKey(stack, key)) continue;
            long size;
            try {
                size = stack.getStackSize();
            } catch (RuntimeException ex) {
                size = 0L;
            }
            if (size > 0L) return stack;
            if (fallback == null) fallback = stack;
        }
        return fallback;
    }

    private static boolean matchesKey(IAEStack<?> stack, ResourceRef key) {
        try {
            return key.key()
                .equals(AeResourceJson.key(stack));
        } catch (RuntimeException ex) {
            return false;
        }
    }

    private static IAEStack<?> constructForKey(ResourceRef key) {
        if (key.isItem()) {
            if (key.nbtDigest != null && !key.nbtDigest.isEmpty()) return null;
            Object obj;
            try {
                obj = Item.itemRegistry == null ? null : Item.itemRegistry.getObject(key.item);
            } catch (RuntimeException ex) {
                obj = null;
            }
            if (!(obj instanceof Item)) return null;
            int meta = key.meta < 0 ? 0 : key.meta;
            ItemStack stack = new ItemStack((Item) obj, 1, meta);
            try {
                return AEItemStack.create(stack);
            } catch (RuntimeException ex) {
                return null;
            }
        }
        if (key.isFluid()) {
            Fluid fluid;
            try {
                fluid = FluidRegistry.getFluid(key.fluid);
            } catch (RuntimeException | LinkageError ex) {
                fluid = null;
            }
            if (fluid == null) return null;
            try {
                return AEFluidStack.create(new FluidStack(fluid, 1));
            } catch (RuntimeException ex) {
                return null;
            }
        }
        return null;
    }

    @SuppressWarnings({ "rawtypes", "unchecked" })
    private static IAEStack<?> extract(IMEMonitor<?> monitor, IAEStack<?> request, Actionable mode) {
        BaseActionSource source = AeSystem.source();
        try {
            return ((IMEInventory) monitor).extractItems(request, mode, source);
        } catch (TeaException ex) {
            throw ex;
        } catch (RuntimeException ex) {
            throw new TeaException(ErrorCodes.INTERNAL, "AE storage extraction failed: " + message(ex), ex);
        }
    }

    @SuppressWarnings({ "rawtypes", "unchecked" })
    private static long inject(IMEMonitor<?> monitor, IAEStack<?> request, long amount, Actionable mode) {
        BaseActionSource source = AeSystem.source();
        IAEStack<?> leftover;
        try {
            leftover = ((IMEInventory) monitor).injectItems(request, mode, source);
        } catch (TeaException ex) {
            throw ex;
        } catch (RuntimeException ex) {
            throw new TeaException(ErrorCodes.INTERNAL, "AE storage injection failed: " + message(ex), ex);
        }
        if (leftover == null) return amount;
        long left = leftover.getStackSize();
        if (left < 0L) left = 0L;
        if (left > amount) left = amount;
        return amount - left;
    }

    @SuppressWarnings({ "rawtypes", "unchecked" })
    private static IAEStack<?> toAeStack(AeStoredResource stack, long amount) {
        if (stack == null || amount <= 0L) {
            throw new TeaException(ErrorCodes.BAD_STATE, "cannot create an AE stack without a positive amount");
        }
        if (stack.isItem()) {
            ItemStackData data = stack.item;
            if (data == null) throw new TeaException(ErrorCodes.BAD_STATE, "item resource is missing stack data");
            Object obj;
            try {
                obj = Item.itemRegistry == null ? null : Item.itemRegistry.getObject(data.item);
            } catch (RuntimeException ex) {
                obj = null;
            }
            if (!(obj instanceof Item)) {
                throw new TeaException(ErrorCodes.UNSUPPORTED, "unknown item '" + data.item + "'");
            }
            int meta = data.meta < 0 ? 0 : data.meta;
            ItemStack mcStack = new ItemStack((Item) obj, 1, meta);
            if (data.nbt != null) {
                NBTTagCompound tag;
                try {
                    tag = NbtJson.toNbt(data.nbt);
                } catch (RuntimeException ex) {
                    throw new TeaException(
                        ErrorCodes.BAD_STATE,
                        "invalid item NBT for '" + data.item + "': " + message(ex),
                        ex);
                }
                mcStack.setTagCompound(tag);
            }
            IAEItemStack aeStack;
            try {
                aeStack = AEItemStack.create(mcStack);
            } catch (RuntimeException ex) {
                throw new TeaException(
                    ErrorCodes.BAD_STATE,
                    "could not convert item '" + data.item + "' to an AE stack: " + message(ex),
                    ex);
            }
            if (aeStack == null) {
                throw new TeaException(
                    ErrorCodes.BAD_STATE,
                    "could not convert item '" + data.item + "' to an AE stack");
            }
            aeStack.setStackSize(amount);
            return aeStack;
        }
        if (stack.isFluid()) {
            FluidStackData data = stack.fluid;
            if (data == null || data.fluid == null || data.fluid.isEmpty()) {
                throw new TeaException(ErrorCodes.BAD_STATE, "fluid resource is missing stack data");
            }
            Fluid fluid;
            try {
                fluid = FluidRegistry.getFluid(data.fluid);
            } catch (RuntimeException | LinkageError ex) {
                fluid = null;
            }
            if (fluid == null) {
                throw new TeaException(ErrorCodes.UNSUPPORTED, "unknown fluid '" + data.fluid + "'");
            }
            IAEFluidStack aeStack;
            try {
                aeStack = AEFluidStack.create(new FluidStack(fluid, 1));
            } catch (RuntimeException ex) {
                throw new TeaException(
                    ErrorCodes.BAD_STATE,
                    "could not convert fluid '" + data.fluid + "' to an AE stack: " + message(ex),
                    ex);
            }
            if (aeStack == null) {
                throw new TeaException(
                    ErrorCodes.BAD_STATE,
                    "could not convert fluid '" + data.fluid + "' to an AE stack");
            }
            aeStack.setStackSize(amount);
            return aeStack;
        }
        throw new TeaException(ErrorCodes.BAD_STATE, "unsupported AE resource kind");
    }

    private static AeStoredResource toStored(IAEStack<?> stack, long amount, String kind) {
        if (stack == null || amount <= 0L) return null;
        try {
            if ("item".equals(kind)) {
                ItemStackData data = AeResourceJson.itemData(stack);
                if (data == null) return null;
                return AeStoredResource.item(data, amount, false);
            }
            FluidStackData data = AeResourceJson.fluidData(stack);
            if (data == null) return null;
            return AeStoredResource.fluid(data, amount, false);
        } catch (RuntimeException ex) {
            return null;
        }
    }

    private static String message(Throwable t) {
        if (t == null) return "unknown error";
        String message = t.getMessage();
        return message == null || message.isEmpty() ? t.toString() : message;
    }
}
