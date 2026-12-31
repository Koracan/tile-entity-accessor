package com.koracan.tea.model;

import java.util.List;
import java.util.Optional;

public interface WorldGateway {

    long gameTime();

    List<ContainerRef> listLoaded();

    ContainerAccess open(String handle) throws TeaException;

    Optional<ContainerAccess> openIfPresent(String handle);
}
