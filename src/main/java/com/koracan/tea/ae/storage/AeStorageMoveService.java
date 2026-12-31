package com.koracan.tea.ae.storage;

import java.util.List;

import com.koracan.tea.ae.AeStoredResource;
import com.koracan.tea.ae.ResourceRef;
import com.koracan.tea.core.FluidSelector;
import com.koracan.tea.core.SlotSelector;
import com.koracan.tea.core.TransferService;
import com.koracan.tea.model.ContainerAccess;
import com.koracan.tea.model.ErrorCodes;
import com.koracan.tea.model.FluidPortAccess;
import com.koracan.tea.model.SlotAccess;
import com.koracan.tea.model.WorldGateway;

public final class AeStorageMoveService {

    private final AeStorageAccess access;
    private final WorldGateway gateway;
    private final AeStorageExtraction extraction;
    private final AeStorageInjection injection;

    public AeStorageMoveService(AeStorageAccess access, WorldGateway gateway) {
        if (access == null) throw new IllegalArgumentException("access must not be null");
        if (gateway == null) throw new IllegalArgumentException("gateway must not be null");
        this.access = access;
        this.gateway = gateway;
        this.extraction = new AeStorageExtraction(access);
        this.injection = new AeStorageInjection(access);
    }

    public StorageMoveResult extract(StorageExtractRequest request) {
        if (request == null) throw ErrorCodes.invalidParams("missing required parameter 'handle'");
        String handle = request.handle;
        ResourceRef key = request.resource;
        StorageSelect to = request.to;
        SlotSelector itemTo = null;
        FluidSelector fluidTo = null;
        if (key.isItem()) {
            itemTo = itemSelector(to, "to");
        } else {
            fluidTo = fluidSelector(to, "to");
        }
        access.checkNetwork(handle);
        AeStoredResource available = access.simulateExtract(handle, key, request.count);
        long availableCount = available == null || available.count <= 0 ? 0L : Math.min(available.count, request.count);
        ContainerAccess destination = gateway.open(to.handle);
        if (key.isItem()) {
            List<SlotAccess> slots = AeStorageMoveSupport.dedupeSlots(TransferService.selectSlots(destination, itemTo));
            if (availableCount <= 0 || available.item == null) {
                return AeStorageMoveSupport.result(0L, request.dryRun);
            }
            return extraction.extractItems(handle, available, availableCount, slots, request.dryRun);
        }
        List<FluidPortAccess> ports = AeStorageMoveSupport
            .dedupeFluidPorts(TransferService.selectFluidPorts(destination, fluidTo));
        if (availableCount <= 0 || available.fluid == null) {
            return AeStorageMoveSupport.result(0L, request.dryRun);
        }
        return extraction.extractFluids(handle, available, availableCount, ports, request.dryRun);
    }

    public StorageMoveResult inject(StorageInjectRequest request) {
        if (request == null) throw ErrorCodes.invalidParams("missing required parameter 'handle'");
        String handle = request.handle;
        StorageSelect from = request.from;
        ResourceRef key = request.resource;
        SlotSelector itemFrom = null;
        FluidSelector fluidFrom = null;
        if (key != null) {
            if (key.isItem()) {
                itemFrom = itemSelector(from, "from");
            } else {
                fluidFrom = fluidSelector(from, "from");
            }
        } else if (from.port != null) {
            fluidFrom = fluidSelector(from, "from");
        } else if (from.slot != null || from.owner != null) {
            itemFrom = itemSelector(from, "from");
        } else {
            itemFrom = new SlotSelector(from.handle, null, from.role);
            fluidFrom = new FluidSelector(from.handle, null, from.role);
        }
        access.checkNetwork(handle);
        ContainerAccess source = gateway.open(from.handle);
        boolean itemChannel;
        if (key != null) {
            itemChannel = key.isItem();
        } else if (from.port != null) {
            itemChannel = false;
        } else if (from.slot != null || from.owner != null) {
            itemChannel = true;
        } else {
            itemChannel = AeStorageMoveSupport.hasSelectableSlots(source, from.role);
            if (!itemChannel) itemChannel = !AeStorageMoveSupport.hasSelectableFluidPorts(source, from.role);
        }
        if (itemChannel) {
            List<SlotAccess> slots = AeStorageMoveSupport.dedupeSlots(TransferService.selectSlots(source, itemFrom));
            return injection.injectItems(handle, key, slots, request.count, request.dryRun);
        }
        List<FluidPortAccess> ports = AeStorageMoveSupport
            .dedupeFluidPorts(TransferService.selectFluidPorts(source, fluidFrom));
        return injection.injectFluids(handle, key, ports, request.count, request.dryRun);
    }

    private static SlotSelector itemSelector(StorageSelect select, String key) {
        if (select.port != null) {
            throw ErrorCodes.invalidParams("parameter '" + key + ".port' is only supported for fluid resources");
        }
        return new SlotSelector(select.handle, select.slot, select.role, select.owner);
    }

    private static FluidSelector fluidSelector(StorageSelect select, String key) {
        if (select.slot != null) {
            throw ErrorCodes.invalidParams("parameter '" + key + ".slot' is only supported for item resources");
        }
        if (select.owner != null) {
            throw ErrorCodes.invalidParams("parameter '" + key + ".owner' is only supported for item resources");
        }
        return new FluidSelector(select.handle, select.port, select.role);
    }
}
