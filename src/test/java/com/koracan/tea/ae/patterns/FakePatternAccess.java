package com.koracan.tea.ae.patterns;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import com.koracan.tea.ae.AeStoredResource;
import com.koracan.tea.core.SlotSelector;
import com.koracan.tea.model.ErrorCodes;
import com.koracan.tea.model.Pos;
import com.koracan.tea.model.TeaException;

/** In-memory fake of {@link AePatternAccess} for pure service transaction tests. */
public final class FakePatternAccess implements AePatternAccess {

    public static final class Token implements PatternItemToken {

        public final String name;
        public final PatternViewData view;

        public Token(String name, PatternViewData view) {
            this.name = name;
            this.view = view;
        }

        @Override
        public String toString() {
            return name;
        }
    }

    public static final class SlotState {

        public Token item;
        public PatternViewData view;
        public boolean listed;
    }

    public static final class ProviderState {

        public final String networkHandle;
        public final String node;
        public final Pos pos;
        public final int side;
        public final String type;
        public final String name;
        public final List<SlotState> slots = new ArrayList<SlotState>();

        ProviderState(String networkHandle, String node, Pos pos, int side, String type, String name, int slotCount) {
            this.networkHandle = networkHandle;
            this.node = node;
            this.pos = pos;
            this.side = side;
            this.type = type;
            this.name = name;
            for (int i = 0; i < Math.max(0, slotCount); i++) slots.add(new SlotState());
        }
    }

    public static final class SetSlotCall {

        public final String node;
        public final int slot;
        public final PatternItemToken item;

        SetSlotCall(String node, int slot, PatternItemToken item) {
            this.node = node;
            this.slot = slot;
            this.item = item;
        }
    }

    private final Map<String, ProviderState> providers = new LinkedHashMap<String, ProviderState>();
    private final Map<String, String> nodeNetworks = new LinkedHashMap<String, String>();
    private final Set<String> nonProviderNodes = new LinkedHashSet<String>();
    private final Set<String> networks = new LinkedHashSet<String>();

    public int encodeCalls;
    public PatternSpecData lastSpec;
    public RuntimeException encodeFailure;
    public PatternViewData nextEncodedView;
    private int tokenCounter;

    public int blanks;
    public boolean blankConsumeFails;
    public boolean restoreBlankResult = true;
    public int blankConsumeAttempts;
    public int blankConsumes;
    public int blankRestores;

    public boolean networkCanAcceptResult = true;
    public boolean networkAcceptResult = true;
    public int networkCanAcceptCalls;
    public int networkAcceptCalls;
    public final List<PatternItemToken> networkAccepted = new ArrayList<PatternItemToken>();

    public boolean worldCanAcceptResult = true;
    public boolean worldAcceptResult = true;
    public RuntimeException worldCanAcceptFailure;
    public RuntimeException worldAcceptFailure;
    public int worldCanAcceptCalls;
    public int worldAcceptCalls;
    public final List<PatternItemToken> worldAccepted = new ArrayList<PatternItemToken>();
    public SlotSelector lastWorldSelector;

    public boolean recognitionFails;
    public boolean clearVerificationFails;
    public int setSlotCalls;
    public final List<SetSlotCall> setSlotHistory = new ArrayList<SetSlotCall>();

    public void addNetwork(String handle) {
        networks.add(handle);
    }

    public ProviderState addProvider(String networkHandle, String node, Pos pos, int side, String type, String name,
        int slotCount) {
        networks.add(networkHandle);
        ProviderState state = new ProviderState(networkHandle, node, pos, side, type, name, slotCount);
        providers.put(node, state);
        nodeNetworks.put(node, networkHandle);
        return state;
    }

    public void addNonProviderNode(String networkHandle, String node) {
        networks.add(networkHandle);
        nodeNetworks.put(node, networkHandle);
        nonProviderNodes.add(node);
    }

    public Token setProviderSlot(String node, int slot, String tokenName, PatternViewData view) {
        ProviderState state = requireProviderByNode(node);
        Token token = new Token(tokenName, view);
        SlotState slotState = state.slots.get(slot);
        slotState.item = token;
        slotState.view = view;
        slotState.listed = true;
        return token;
    }

    public void clearProviderSlot(String node, int slot) {
        ProviderState state = requireProviderByNode(node);
        SlotState slotState = state.slots.get(slot);
        slotState.item = null;
        slotState.view = null;
        slotState.listed = false;
    }

    public SlotState slotState(String node, int slot) {
        return requireProviderByNode(node).slots.get(slot);
    }

    @Override
    public List<PatternProviderSnapshot> listProviders(String networkHandle) {
        requireNetwork(networkHandle);
        List<PatternProviderSnapshot> out = new ArrayList<PatternProviderSnapshot>();
        for (ProviderState state : providers.values()) {
            if (state.networkHandle.equals(networkHandle)) out.add(snapshot(state));
        }
        return out;
    }

    @Override
    public PatternProviderSnapshot providerInNetwork(String networkHandle, String providerNode) {
        requireNetwork(networkHandle);
        String nodeNetwork = nodeNetworks.get(providerNode);
        if (nodeNetwork == null || !nodeNetwork.equals(networkHandle)) {
            throw new TeaException(
                ErrorCodes.UNKNOWN_HANDLE,
                "AE node " + providerNode + " is not a pattern provider of network " + networkHandle);
        }
        if (nonProviderNodes.contains(providerNode)) {
            throw new TeaException(ErrorCodes.UNSUPPORTED, "AE node is not an interface pattern provider");
        }
        return snapshot(requireProviderByNode(providerNode));
    }

    @Override
    public PatternProviderSnapshot resolveProvider(String providerNode) {
        return snapshot(resolveState(providerNode));
    }

    private ProviderState resolveState(String providerNode) {
        String nodeNetwork = nodeNetworks.get(providerNode);
        if (nodeNetwork == null) {
            throw new TeaException(ErrorCodes.UNKNOWN_HANDLE, "Unknown AE node handle: " + providerNode);
        }
        if (nonProviderNodes.contains(providerNode)) {
            throw new TeaException(ErrorCodes.UNSUPPORTED, "AE node is not an interface pattern provider");
        }
        return requireProviderByNode(providerNode);
    }

    private ProviderState requireProviderByNode(String providerNode) {
        ProviderState state = providers.get(providerNode);
        if (state == null) {
            throw new TeaException(ErrorCodes.UNKNOWN_HANDLE, "Unknown AE node handle: " + providerNode);
        }
        return state;
    }

    private void requireNetwork(String networkHandle) {
        if (networkHandle == null || !networks.contains(networkHandle)) {
            throw new TeaException(ErrorCodes.UNKNOWN_HANDLE, "Unknown AE network handle: " + networkHandle);
        }
    }

    private static PatternProviderSnapshot snapshot(ProviderState state) {
        List<PatternSlotSnapshot> slots = new ArrayList<PatternSlotSnapshot>();
        for (int i = 0; i < state.slots.size(); i++) {
            SlotState slot = state.slots.get(i);
            if (slot.item == null) {
                slots.add(PatternSlotSnapshot.empty(i));
            } else {
                slots.add(new PatternSlotSnapshot(i, true, slot.item, slot.view));
            }
        }
        return new PatternProviderSnapshot(
            state.networkHandle,
            state.node,
            state.pos,
            state.side,
            state.type,
            state.name,
            state.slots.size(),
            slots);
    }

    @Override
    public PatternItemToken encodePattern(String providerNode, PatternSpecData spec) {
        encodeCalls++;
        lastSpec = spec;
        resolveState(providerNode);
        if (encodeFailure != null) throw encodeFailure;
        PatternViewData view = nextEncodedView != null ? nextEncodedView
            : new PatternViewData(
                spec.type,
                Collections.<AeStoredResource>emptyList(),
                Collections.<AeStoredResource>emptyList(),
                spec.substitutes,
                spec.beSubstitute,
                true);
        tokenCounter++;
        return new Token("encoded-" + tokenCounter, view);
    }

    @Override
    public boolean hasBlankPattern(String networkHandle) {
        requireNetwork(networkHandle);
        return blanks > 0;
    }

    @Override
    public boolean consumeBlankPattern(String networkHandle) {
        requireNetwork(networkHandle);
        blankConsumeAttempts++;
        if (blankConsumeFails) return false;
        if (blanks <= 0) return false;
        blanks--;
        blankConsumes++;
        return true;
    }

    @Override
    public boolean restoreBlankPattern(String networkHandle) {
        requireNetwork(networkHandle);
        blankRestores++;
        if (restoreBlankResult) blanks++;
        return restoreBlankResult;
    }

    @Override
    public boolean networkCanAccept(String networkHandle, PatternItemToken item) {
        requireNetwork(networkHandle);
        networkCanAcceptCalls++;
        return networkCanAcceptResult;
    }

    @Override
    public boolean networkAccept(String networkHandle, PatternItemToken item) {
        requireNetwork(networkHandle);
        networkAcceptCalls++;
        if (!networkAcceptResult) return false;
        networkAccepted.add(item);
        return true;
    }

    @Override
    public boolean networkRemove(String networkHandle, PatternItemToken item) {
        requireNetwork(networkHandle);
        return networkAccepted.remove(item);
    }

    @Override
    public void setSlot(String providerNode, int slot, PatternItemToken item) {
        ProviderState state = resolveState(providerNode);
        if (slot < 0 || slot >= state.slots.size()) {
            throw new TeaException(ErrorCodes.BAD_STATE, "Pattern slot out of range: " + slot);
        }
        setSlotCalls++;
        setSlotHistory.add(new SetSlotCall(providerNode, slot, item));
        SlotState slotState = state.slots.get(slot);
        if (item == null) {
            slotState.item = null;
            slotState.view = null;
            slotState.listed = false;
        } else {
            Token token = (Token) item;
            slotState.item = token;
            slotState.view = token.view;
            slotState.listed = true;
        }
    }

    @Override
    public boolean isRecognized(String providerNode, int slot, PatternItemToken item) {
        ProviderState state = resolveState(providerNode);
        if (recognitionFails) return false;
        if (slot < 0 || slot >= state.slots.size()) return false;
        SlotState slotState = state.slots.get(slot);
        return slotState.item == item && slotState.listed;
    }

    @Override
    public boolean isCleared(String providerNode, int slot, PatternItemToken removed) {
        ProviderState state = resolveState(providerNode);
        if (clearVerificationFails) return false;
        if (slot < 0 || slot >= state.slots.size()) return false;
        SlotState slotState = state.slots.get(slot);
        return slotState.item == null && !slotState.listed;
    }

    @Override
    public boolean worldCanAccept(SlotSelector selector, PatternItemToken item) {
        worldCanAcceptCalls++;
        lastWorldSelector = selector;
        if (worldCanAcceptFailure != null) throw worldCanAcceptFailure;
        return worldCanAcceptResult;
    }

    @Override
    public boolean worldAccept(SlotSelector selector, PatternItemToken item) {
        worldAcceptCalls++;
        lastWorldSelector = selector;
        if (worldAcceptFailure != null) throw worldAcceptFailure;
        if (!worldAcceptResult) return false;
        worldAccepted.add(item);
        return true;
    }
}
