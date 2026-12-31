package com.koracan.tea.ae.patterns;

import java.util.List;

import com.koracan.tea.core.SlotSelector;

public interface AePatternAccess {

    List<PatternProviderSnapshot> listProviders(String networkHandle);

    PatternProviderSnapshot providerInNetwork(String networkHandle, String providerNode);

    PatternProviderSnapshot resolveProvider(String providerNode);

    PatternItemToken encodePattern(String providerNode, PatternSpecData spec);

    boolean hasBlankPattern(String networkHandle);

    boolean consumeBlankPattern(String networkHandle);

    boolean restoreBlankPattern(String networkHandle);

    boolean networkCanAccept(String networkHandle, PatternItemToken item);

    boolean networkAccept(String networkHandle, PatternItemToken item);

    boolean networkRemove(String networkHandle, PatternItemToken item);

    void setSlot(String providerNode, int slot, PatternItemToken item);

    boolean isRecognized(String providerNode, int slot, PatternItemToken item);

    boolean isCleared(String providerNode, int slot, PatternItemToken removed);

    boolean worldCanAccept(SlotSelector selector, PatternItemToken item);

    boolean worldAccept(SlotSelector selector, PatternItemToken item);
}
