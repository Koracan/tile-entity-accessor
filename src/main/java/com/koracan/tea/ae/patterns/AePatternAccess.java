package com.koracan.tea.ae.patterns;

import java.util.List;

import com.koracan.tea.core.SlotSelector;

/**
 * Access seam between the pure pattern service and the live AE2 world. Implementations run on the server tick thread
 * and throw {@code TeaException} for unknown/unsupported handles.
 */
public interface AePatternAccess {

    /** All interface pattern providers of a network. Unknown network handles throw TeaException(-32000). */
    List<PatternProviderSnapshot> listProviders(String networkHandle);

    /** Resolves a provider that must belong to the given network. */
    PatternProviderSnapshot providerInNetwork(String networkHandle, String providerNode);

    /** Resolves any interface pattern provider node by its node handle. */
    PatternProviderSnapshot resolveProvider(String providerNode);

    /** Validates and encodes a pattern spec into an encoded pattern item for the given provider's world. */
    PatternItemToken encodePattern(String providerNode, PatternSpecData spec);

    /** True when the network item storage can provide one blank pattern (simulated extraction). */
    boolean hasBlankPattern(String networkHandle);

    /** Extracts exactly one blank pattern from network item storage; false when none was available. */
    boolean consumeBlankPattern(String networkHandle);

    /** Best-effort re-injection of one blank pattern into network item storage for rollback. */
    boolean restoreBlankPattern(String networkHandle);

    /** True when network item storage can accept the whole pattern item stack (simulated injection). */
    boolean networkCanAccept(String networkHandle, PatternItemToken item);

    /**
     * Injects the pattern item stack into network item storage; returns false (and compensates) unless fully stored.
     */
    boolean networkAccept(String networkHandle, PatternItemToken item);

    /** Writes (or clears when item is null) one provider slot through AE's pattern inventory and save hook. */
    void setSlot(String providerNode, int slot, PatternItemToken item);

    /** Verifies the slot holds item and the interface crafting list recognizes it. */
    boolean isRecognized(String providerNode, int slot, PatternItemToken item);

    /** Verifies the slot is empty and the interface crafting list no longer lists the removed pattern. */
    boolean isCleared(String providerNode, int slot, PatternItemToken removed);

    /** Simulates accepting the pattern item stack into the world container selection. */
    boolean worldCanAccept(SlotSelector selector, PatternItemToken item);

    /** Inserts the pattern item stack into the world container selection; returns false unless fully inserted. */
    boolean worldAccept(SlotSelector selector, PatternItemToken item);
}
