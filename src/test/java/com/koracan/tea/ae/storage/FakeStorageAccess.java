package com.koracan.tea.ae.storage;

import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;

import com.koracan.tea.ae.AeResourceViews;
import com.koracan.tea.ae.AeStoredResource;
import com.koracan.tea.ae.ResourceRef;
import com.koracan.tea.model.ErrorCodes;
import com.koracan.tea.model.FluidStackData;
import com.koracan.tea.model.ItemStackData;
import com.koracan.tea.model.TeaException;

/** In-memory fake AE storage with per-key capacity limits and apply-failure hooks. */
final class FakeStorageAccess implements AeStorageAccess {

    final String handle;
    final Map<String, AeStoredResource> stored = new LinkedHashMap<String, AeStoredResource>();
    final Map<String, Long> injectLimits = new HashMap<String, Long>();
    final java.util.Set<String> notLoaded = new java.util.HashSet<String>();
    int checkNetworkCalls;
    int simulateExtractCalls;
    int extractCalls;
    int simulateInjectCalls;
    int injectCalls;
    RuntimeException failNextExtract;
    RuntimeException failNextInject;

    FakeStorageAccess(String handle) {
        this.handle = handle;
    }

    FakeStorageAccess notLoaded() {
        notLoaded.add(handle);
        return this;
    }

    FakeStorageAccess addItem(ItemStackData data, long count) {
        String key = AeResourceViews.key(data);
        AeStoredResource existing = stored.get(key);
        long total = existing == null ? count : existing.count + count;
        stored.put(key, AeStoredResource.item(data, total, false));
        return this;
    }

    FakeStorageAccess addFluid(FluidStackData data, long count) {
        String key = AeResourceViews.key(data);
        AeStoredResource existing = stored.get(key);
        long total = existing == null ? count : existing.count + count;
        stored.put(key, AeStoredResource.fluid(data, total, false));
        return this;
    }

    FakeStorageAccess injectLimit(ItemStackData data, long limit) {
        injectLimits.put(AeResourceViews.key(data), Long.valueOf(limit));
        return this;
    }

    FakeStorageAccess injectLimitFluid(String fluid, long limit) {
        injectLimits.put(AeResourceViews.key(new FluidStackData(fluid, 1)), Long.valueOf(limit));
        return this;
    }

    long itemCount(ItemStackData data) {
        AeStoredResource resource = stored.get(AeResourceViews.key(data));
        return resource == null ? 0L : resource.count;
    }

    long fluidCount(String fluid) {
        AeStoredResource resource = stored.get(AeResourceViews.key(new FluidStackData(fluid, 1)));
        return resource == null ? 0L : resource.count;
    }

    private void validate(String networkHandle) {
        checkNetworkCalls++;
        if (notLoaded.contains(networkHandle)) {
            throw new TeaException(ErrorCodes.NOT_LOADED, "AE network not loaded: " + networkHandle);
        }
        if (!handle.equals(networkHandle)) {
            throw new TeaException(ErrorCodes.UNKNOWN_HANDLE, "Unknown AE network handle: " + networkHandle);
        }
    }

    @Override
    public void checkNetwork(String networkHandle) {
        validate(networkHandle);
    }

    @Override
    public AeStoredResource simulateExtract(String networkHandle, ResourceRef key, long maxAmount) {
        validate(networkHandle);
        simulateExtractCalls++;
        if (key == null || maxAmount <= 0L) return null;
        AeStoredResource resource = stored.get(key.key());
        if (resource == null || resource.count <= 0) return null;
        long amount = Math.min(resource.count, maxAmount);
        if (amount <= 0) return null;
        return copyWithCount(resource, amount);
    }

    @Override
    public AeStoredResource extract(String networkHandle, AeStoredResource stack, long amount) {
        validate(networkHandle);
        extractCalls++;
        if (failNextExtract != null) {
            RuntimeException failure = failNextExtract;
            failNextExtract = null;
            throw failure;
        }
        if (stack == null || amount <= 0L) return null;
        String key = resourceKey(stack);
        if (key == null) return null;
        AeStoredResource resource = stored.get(key);
        if (resource == null || resource.count <= 0) return null;
        long actual = Math.min(resource.count, amount);
        if (actual <= 0) return null;
        long left = resource.count - actual;
        if (left <= 0) {
            stored.remove(key);
        } else {
            stored.put(key, copyWithCount(resource, left));
        }
        return copyWithCount(resource, actual);
    }

    @Override
    public long simulateInject(String networkHandle, AeStoredResource stack, long amount) {
        validate(networkHandle);
        simulateInjectCalls++;
        return capacity(stack, amount);
    }

    @Override
    public long inject(String networkHandle, AeStoredResource stack, long amount) {
        validate(networkHandle);
        injectCalls++;
        if (failNextInject != null) {
            RuntimeException failure = failNextInject;
            failNextInject = null;
            throw failure;
        }
        long accepted = capacity(stack, amount);
        if (accepted <= 0) return 0L;
        String key = resourceKey(stack);
        if (key == null) return 0L;
        AeStoredResource resource = stored.get(key);
        long total = (resource == null ? 0L : resource.count) + accepted;
        stored.put(key, copyWithCount(stack, total));
        return accepted;
    }

    private long capacity(AeStoredResource stack, long amount) {
        if (stack == null || amount <= 0L) return 0L;
        String key = resourceKey(stack);
        if (key == null) return 0L;
        Long limit = injectLimits.get(key);
        if (limit == null) return amount;
        AeStoredResource existing = stored.get(key);
        long current = existing == null ? 0L : existing.count;
        long space = Math.max(0L, limit.longValue() - current);
        return Math.min(amount, space);
    }

    private static String resourceKey(AeStoredResource stack) {
        if (stack == null) return null;
        if (stack.isItem() && stack.item != null) return AeResourceViews.key(stack.item);
        if (stack.isFluid() && stack.fluid != null) return AeResourceViews.key(stack.fluid);
        return null;
    }

    private static AeStoredResource copyWithCount(AeStoredResource resource, long count) {
        if (resource.isItem()) return AeStoredResource.item(resource.item, count, false);
        return AeStoredResource.fluid(resource.fluid, count, false);
    }
}
