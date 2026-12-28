package com.koracan.bea.ae.storage;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import com.koracan.bea.model.BeaException;
import com.koracan.bea.model.ContainerAccess;
import com.koracan.bea.model.ContainerRef;
import com.koracan.bea.model.ErrorCodes;
import com.koracan.bea.model.WorldGateway;

/** In-memory world gateway for storage move tests. */
final class FakeWorld implements WorldGateway {

    final Map<String, ContainerAccess> containers = new LinkedHashMap<String, ContainerAccess>();
    final List<ContainerRef> refs = new ArrayList<ContainerRef>();
    final java.util.Set<String> notLoaded = new java.util.HashSet<String>();
    int openCalls;

    FakeWorld add(ContainerAccess container) {
        containers.put(container.handle(), container);
        refs.add(
            new ContainerRef(
                container.handle(),
                container.kind(),
                container.name(),
                container.pos(),
                container.machine()));
        return this;
    }

    FakeWorld markNotLoaded(String handle) {
        notLoaded.add(handle);
        return this;
    }

    @Override
    public long gameTime() {
        return 0L;
    }

    @Override
    public List<ContainerRef> listLoaded() {
        return new ArrayList<ContainerRef>(refs);
    }

    @Override
    public ContainerAccess open(String handle) throws BeaException {
        openCalls++;
        if (notLoaded.contains(handle)) {
            throw new BeaException(ErrorCodes.NOT_LOADED, "container not loaded: " + handle);
        }
        ContainerAccess container = containers.get(handle);
        if (container == null) {
            throw new BeaException(ErrorCodes.UNKNOWN_HANDLE, "unknown handle: " + handle);
        }
        return container;
    }

    @Override
    public Optional<ContainerAccess> openIfPresent(String handle) {
        if (notLoaded.contains(handle)) return Optional.empty();
        return Optional.ofNullable(containers.get(handle));
    }
}
