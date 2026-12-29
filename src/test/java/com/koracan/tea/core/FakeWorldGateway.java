package com.koracan.tea.core;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import com.koracan.tea.model.ContainerAccess;
import com.koracan.tea.model.ContainerRef;
import com.koracan.tea.model.ErrorCodes;
import com.koracan.tea.model.TeaException;
import com.koracan.tea.model.WorldGateway;

/** In-memory world gateway for unit tests. */
final class FakeWorldGateway implements WorldGateway {

    final Map<String, ContainerAccess> containers = new LinkedHashMap<String, ContainerAccess>();
    final List<ContainerRef> refs = new ArrayList<ContainerRef>();
    final Set<String> notLoaded = new HashSet<String>();
    long gameTime;
    int openCalls;
    int openIfPresentCalls;

    FakeWorldGateway add(ContainerAccess container) {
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

    FakeWorldGateway addRef(ContainerRef ref) {
        refs.add(ref);
        return this;
    }

    FakeWorldGateway markNotLoaded(String handle) {
        notLoaded.add(handle);
        return this;
    }

    @Override
    public long gameTime() {
        return gameTime;
    }

    @Override
    public List<ContainerRef> listLoaded() {
        return new ArrayList<ContainerRef>(refs);
    }

    @Override
    public ContainerAccess open(String handle) throws TeaException {
        openCalls++;
        if (notLoaded.contains(handle)) {
            throw new TeaException(ErrorCodes.NOT_LOADED, "container not loaded: " + handle);
        }
        ContainerAccess container = containers.get(handle);
        if (container == null) {
            throw new TeaException(ErrorCodes.UNKNOWN_HANDLE, "unknown handle: " + handle);
        }
        return container;
    }

    @Override
    public Optional<ContainerAccess> openIfPresent(String handle) {
        openIfPresentCalls++;
        if (notLoaded.contains(handle)) return Optional.empty();
        return Optional.ofNullable(containers.get(handle));
    }
}
