package com.koracan.bea.ae;

import java.util.ArrayList;
import java.util.List;

import com.koracan.bea.BeaMod;
import com.koracan.bea.model.FluidStackData;
import com.koracan.bea.model.ItemStackData;

import appeng.api.networking.IGrid;
import appeng.api.networking.storage.IStorageGrid;
import appeng.api.storage.IMEMonitor;
import appeng.api.storage.data.IAEStack;
import appeng.api.storage.data.IAEStackType;
import appeng.api.storage.data.IItemList;
import appeng.util.item.AEFluidStackType;
import appeng.util.item.AEItemStackType;

/** AE2 adapter reading item and fluid storage monitors through the shared {@link AeNetworkIndex}. */
public final class Ae2StorageReadAccess implements AeStorageReadAccess {

    private final AeNetworkIndex index;

    public Ae2StorageReadAccess(AeNetworkIndex index) {
        if (index == null) throw new IllegalArgumentException("index must not be null");
        this.index = index;
    }

    @Override
    public AeStorageSnapshot snapshot(String networkHandle) {
        IGrid grid = index.resolveGrid(networkHandle);
        IStorageGrid storage = null;
        try {
            storage = grid.getCache(IStorageGrid.class);
        } catch (RuntimeException e) {
            storage = null;
        }
        if (storage == null) return AeStorageSnapshot.empty();
        List<AeStoredResource> items = readChannel(storage, AEItemStackType.ITEM_STACK_TYPE, true);
        List<AeStoredResource> fluids = readChannel(storage, AEFluidStackType.FLUID_STACK_TYPE, false);
        return new AeStorageSnapshot(items, fluids);
    }

    private static List<AeStoredResource> readChannel(IStorageGrid storage, IAEStackType<?> type, boolean item) {
        List<AeStoredResource> out = new ArrayList<AeStoredResource>();
        try {
            IMEMonitor<?> monitor = storage.getMEMonitor(type);
            if (monitor == null) return out;
            IItemList<?> list = monitor.getStorageList();
            if (list == null) return out;
            for (Object obj : list) {
                if (!(obj instanceof IAEStack)) continue;
                IAEStack<?> stack = (IAEStack<?>) obj;
                try {
                    long count = stack.getStackSize();
                    if (count < 0) continue;
                    boolean craftable = false;
                    try {
                        craftable = stack.isCraftable();
                    } catch (RuntimeException e) {
                        craftable = false;
                    }
                    if (count <= 0 && !craftable) continue;
                    if (item) {
                        ItemStackData data = AeResourceJson.itemData(stack);
                        if (data == null) continue;
                        out.add(AeStoredResource.item(data, count, craftable));
                    } else {
                        FluidStackData data = AeResourceJson.fluidData(stack);
                        if (data == null) continue;
                        out.add(AeStoredResource.fluid(data, count, craftable));
                    }
                } catch (RuntimeException e) {
                    BeaMod.LOG.warn("ae storage: failed to convert a stored AE stack", e);
                }
            }
        } catch (RuntimeException e) {
            BeaMod.LOG.warn("ae storage: failed to read an AE storage monitor", e);
        }
        return out;
    }
}
