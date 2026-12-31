package com.koracan.tea.ae.patterns;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;

import com.koracan.tea.core.SlotSelector;
import com.koracan.tea.model.ErrorCodes;
import com.koracan.tea.model.ItemLookup;
import com.koracan.tea.model.ItemQuery;
import com.koracan.tea.model.Pos;
import com.koracan.tea.model.TeaException;
import com.koracan.tea.rpc.RpcException;
import com.koracan.tea.world.WriteTransaction;
import com.koracan.tea.world.WriteTransactionException;

public final class AePatternsService {

    public static final int DEFAULT_LIMIT = 100;
    public static final int MAX_LIMIT = 1000;

    private final AePatternAccess access;
    private final ItemLookup lookup;

    public AePatternsService(AePatternAccess access, ItemLookup lookup) {
        if (access == null) throw new IllegalArgumentException("access must not be null");
        this.access = access;
        this.lookup = lookup == null ? ItemLookup.empty() : lookup;
    }

    public ProviderListResponse providersList(ProviderListRequest request) {
        List<PatternProviderSnapshot> providers = new ArrayList<PatternProviderSnapshot>();
        List<PatternProviderSnapshot> all = access.listProviders(request.handle);
        if (all != null) {
            for (PatternProviderSnapshot provider : all) {
                if (provider == null) continue;
                if (request.box != null && !request.box.contains(provider.pos)) continue;
                providers.add(provider);
            }
        }
        sortProviders(providers);
        int total = providers.size();
        int start = Math.min(request.offset, total);
        int end = (int) Math.min((long) total, (long) start + (long) request.limit);
        List<PatternProviderSnapshot> page = new ArrayList<PatternProviderSnapshot>();
        for (int i = start; i < end; i++) page.add(providers.get(i));
        Integer nextOffset = end < total ? Integer.valueOf(end) : null;
        return new ProviderListResponse(page, nextOffset);
    }

    public PatternListResponse patternsList(PatternListRequest request) {
        List<PatternProviderSnapshot> providers = new ArrayList<PatternProviderSnapshot>();
        if (request.provider != null) {
            PatternProviderSnapshot provider = access.providerInNetwork(request.handle, request.provider);
            if (provider != null) providers.add(provider);
        } else {
            List<PatternProviderSnapshot> all = access.listProviders(request.handle);
            if (all != null) {
                for (PatternProviderSnapshot provider : all) {
                    if (provider != null) providers.add(provider);
                }
            }
        }
        sortProviders(providers);
        ItemQuery.Compiled compiledQuery = lookup.compile(request.query);
        List<PatternListEntry> entries = new ArrayList<PatternListEntry>();
        for (PatternProviderSnapshot provider : providers) {
            if (request.box != null && !request.box.contains(provider.pos)) continue;
            List<PatternSlotSnapshot> slots = new ArrayList<PatternSlotSnapshot>(provider.slots);
            Collections.sort(slots, SLOT_ORDER);
            for (PatternSlotSnapshot slot : slots) {
                if (slot == null || !slot.occupied) continue;
                PatternViewData view = slot.view == null ? PatternViewData.invalid() : slot.view;
                if (!view.matchesQueryCompiled(compiledQuery)) continue;
                entries.add(new PatternListEntry(provider.node, slot.slot, view));
            }
        }
        int total = entries.size();
        int start = Math.min(request.offset, total);
        int end = (int) Math.min((long) total, (long) start + (long) request.limit);
        List<PatternListEntry> page = new ArrayList<PatternListEntry>();
        for (int i = start; i < end; i++) page.add(entries.get(i));
        Integer nextOffset = end < total ? Integer.valueOf(end) : null;
        return new PatternListResponse(page, nextOffset);
    }

    public PatternAddResponse patternsAdd(PatternAddRequest request) {
        String providerNode = request.provider;
        PatternProviderSnapshot before = access.resolveProvider(providerNode);
        if (before == null) {
            throw new TeaException(ErrorCodes.UNKNOWN_HANDLE, "Unknown AE pattern provider: " + providerNode);
        }
        PatternItemToken newItem = access.encodePattern(providerNode, request.spec);
        if (newItem == null) {
            throw new TeaException(ErrorCodes.INTERNAL, "Pattern encoding produced no item");
        }
        int slot = chooseSlot(before, request.slot);
        PatternSlotSnapshot oldSlot = before.slot(slot);
        boolean replacing = oldSlot != null && oldSlot.occupied;
        if (replacing && request.slot != null && !request.replace) {
            throw new TeaException(
                ErrorCodes.BAD_STATE,
                "Pattern slot " + slot + " is occupied; pass replace:true to replace it");
        }
        String networkHandle = before.networkHandle;
        if (networkHandle == null || networkHandle.isEmpty()) {
            throw new TeaException(ErrorCodes.INTERNAL, "Provider snapshot has no network handle");
        }
        if (!access.hasBlankPattern(networkHandle)) {
            throw new TeaException(ErrorCodes.NOT_FOUND, "No blank pattern in AE network storage");
        }
        if (replacing && !access.networkCanAccept(networkHandle, oldSlot.item)) {
            throw new TeaException(ErrorCodes.BAD_STATE, "AE network storage cannot accept the replaced pattern item");
        }

        WriteTransaction transaction = new WriteTransaction();
        try {
            transaction.apply(
                "write pattern slot",
                () -> access.setSlot(providerNode, slot, newItem),
                () -> { access.setSlot(providerNode, slot, replacing ? oldSlot.item : null); });
            if (!access.isRecognized(providerNode, slot, newItem)) {
                throw new TeaException(
                    ErrorCodes.BAD_STATE,
                    "Pattern was written to slot " + slot + " but was not recognized by the provider crafting list");
            }
            transaction.apply("consume blank pattern", () -> {
                if (!access.consumeBlankPattern(networkHandle)) {
                    throw new TeaException(
                        ErrorCodes.BAD_STATE,
                        "Blank pattern disappeared from AE network storage during add");
                }
            }, () -> {
                if (!access.restoreBlankPattern(networkHandle)) {
                    throw new IllegalStateException("could not restore blank pattern");
                }
            });
            if (replacing) {
                transaction.apply("store replaced pattern in AE network storage", () -> {
                    if (!access.networkAccept(networkHandle, oldSlot.item)) {
                        throw new TeaException(
                            ErrorCodes.BAD_STATE,
                            "AE network storage could not accept the replaced pattern item");
                    }
                }, () -> {
                    if (!access.networkRemove(networkHandle, oldSlot.item)) {
                        throw new IllegalStateException(
                            "could not remove the replaced pattern from AE network storage");
                    }
                });
            }
            PatternProviderSnapshot after = access.resolveProvider(providerNode);
            PatternSlotSnapshot stored = after == null ? null : after.slot(slot);
            if (stored == null || !stored.occupied || stored.view == null) {
                throw new TeaException(
                    ErrorCodes.INTERNAL,
                    "Pattern was written to slot " + slot + " but could not be read back");
            }
            transaction.commit();
            return new PatternAddResponse(before.node, slot, stored.view);
        } catch (WriteTransactionException failure) {
            throw failure.toApplicationError("pattern operation failed");
        } catch (RuntimeException failure) {
            rollbackOrFail(transaction, failure);
            throw failure;
        }
    }

    private static void rollbackOrFail(WriteTransaction transaction, RuntimeException failure) {
        try {
            transaction.rollback();
        } catch (WriteTransactionException rollbackFailure) {
            throw withRollbackFailure(failure, rollbackFailure);
        }
    }

    private static int chooseSlot(PatternProviderSnapshot provider, Integer explicitSlot) {
        if (explicitSlot != null) {
            int slot = explicitSlot.intValue();
            if (slot >= provider.slotCount) {
                throw ErrorCodes.invalidParams("parameter 'slot' must be between 0 and " + (provider.slotCount - 1));
            }
            return slot;
        }
        for (int i = 0; i < provider.slotCount; i++) {
            PatternSlotSnapshot slot = provider.slot(i);
            if (slot == null || !slot.occupied) return i;
        }
        throw new TeaException(ErrorCodes.BAD_STATE, "Provider has no empty pattern slot");
    }

    public PatternRemoveResponse patternsRemove(PatternRemoveRequest request) {
        String providerNode = request.provider;
        int slot = request.slot;
        SlotSelector selector = request.target;
        PatternProviderSnapshot before = access.resolveProvider(providerNode);
        if (before == null) {
            throw new TeaException(ErrorCodes.UNKNOWN_HANDLE, "Unknown AE pattern provider: " + providerNode);
        }
        if (slot >= before.slotCount) {
            throw ErrorCodes.invalidParams("parameter 'slot' must be between 0 and " + (before.slotCount - 1));
        }
        PatternSlotSnapshot current = before.slot(slot);
        if (current == null || !current.occupied || current.item == null) {
            throw new TeaException(ErrorCodes.NOT_FOUND, "Pattern slot " + slot + " is empty");
        }
        PatternViewData removedView = current.view == null ? PatternViewData.invalid() : current.view;
        String networkHandle = before.networkHandle;
        if (networkHandle == null || networkHandle.isEmpty()) {
            throw new TeaException(ErrorCodes.INTERNAL, "Provider snapshot has no network handle");
        }
        if (selector != null) {
            if (!access.worldCanAccept(selector, current.item)) {
                throw new TeaException(
                    ErrorCodes.BAD_STATE,
                    "Destination selection cannot accept the pattern item from slot " + slot);
            }
        } else if (!access.networkCanAccept(networkHandle, current.item)) {
            throw new TeaException(ErrorCodes.BAD_STATE, "AE network storage cannot accept the pattern item");
        }

        WriteTransaction transaction = new WriteTransaction();
        try {
            transaction.apply(
                "clear pattern slot",
                () -> access.setSlot(providerNode, slot, null),
                () -> { access.setSlot(providerNode, slot, current.item); });
            if (!access.isCleared(providerNode, slot, current.item)) {
                throw new TeaException(
                    ErrorCodes.BAD_STATE,
                    "Pattern slot " + slot + " did not clear or the crafting list was not refreshed");
            }
            if (selector != null) {
                transaction.apply("deliver pattern item to world container", () -> {
                    if (!access.worldAccept(selector, current.item)) {
                        throw new TeaException(ErrorCodes.BAD_STATE, "Destination could not accept the pattern item");
                    }
                }, () -> {});
            } else {
                transaction.apply("deliver pattern item to AE network storage", () -> {
                    if (!access.networkAccept(networkHandle, current.item)) {
                        throw new TeaException(
                            ErrorCodes.BAD_STATE,
                            "AE network storage could not accept the pattern item");
                    }
                }, () -> {
                    if (!access.networkRemove(networkHandle, current.item)) {
                        throw new IllegalStateException("could not remove delivered pattern from AE network storage");
                    }
                });
            }
            transaction.commit();
            return new PatternRemoveResponse(removedView);
        } catch (WriteTransactionException failure) {
            throw failure.toApplicationError("pattern operation failed");
        } catch (RuntimeException failure) {
            rollbackOrFail(transaction, failure);
            throw failure;
        }
    }

    private static RuntimeException withRollbackFailure(RuntimeException failure,
        WriteTransactionException rollbackFailure) {
        String note = rollbackFailure.note();
        String message = (failure.getMessage() == null ? failure.toString() : failure.getMessage()) + note;
        if (failure instanceof TeaException) {
            TeaException tea = (TeaException) failure;
            return new TeaException(tea.code, message, tea);
        }
        if (failure instanceof RpcException) {
            RpcException rpc = (RpcException) failure;
            return new RpcException(rpc.code, message, rpc.data);
        }
        return new TeaException(ErrorCodes.INTERNAL, "pattern operation failed: " + message, failure);
    }

    private static void sortProviders(List<PatternProviderSnapshot> providers) {
        Collections.sort(providers, PROVIDER_ORDER);
    }

    private static final Comparator<PatternSlotSnapshot> SLOT_ORDER = new Comparator<PatternSlotSnapshot>() {

        @Override
        public int compare(PatternSlotSnapshot a, PatternSlotSnapshot b) {
            int sa = a == null ? Integer.MAX_VALUE : a.slot;
            int sb = b == null ? Integer.MAX_VALUE : b.slot;
            return Integer.compare(sa, sb);
        }
    };

    private static final Comparator<PatternProviderSnapshot> PROVIDER_ORDER = new Comparator<PatternProviderSnapshot>() {

        @Override
        public int compare(PatternProviderSnapshot a, PatternProviderSnapshot b) {
            Pos pa = a == null || a.pos == null ? new Pos(0, 0, 0, 0) : a.pos;
            Pos pb = b == null || b.pos == null ? new Pos(0, 0, 0, 0) : b.pos;
            int cmp = Integer.compare(pa.dim, pb.dim);
            if (cmp != 0) return cmp;
            cmp = Integer.compare(pa.x, pb.x);
            if (cmp != 0) return cmp;
            cmp = Integer.compare(pa.y, pb.y);
            if (cmp != 0) return cmp;
            cmp = Integer.compare(pa.z, pb.z);
            if (cmp != 0) return cmp;
            cmp = Integer.compare(a == null ? 0 : a.side, b == null ? 0 : b.side);
            if (cmp != 0) return cmp;
            String ta = a == null || a.type == null ? "" : a.type;
            String tb = b == null || b.type == null ? "" : b.type;
            cmp = ta.compareTo(tb);
            if (cmp != 0) return cmp;
            String na = a == null || a.node == null ? "" : a.node;
            String nb = b == null || b.node == null ? "" : b.node;
            return na.compareTo(nb);
        }
    };
}
