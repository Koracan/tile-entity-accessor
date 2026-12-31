package com.koracan.tea.ae.config;

import java.util.List;

public interface AePartConfigAccess {

    List<AePartSummary> listParts(String networkHandle);

    AePartSnapshot readPart(String nodeHandle);

    void applyPatch(AePartConfigPatch patch);
}
