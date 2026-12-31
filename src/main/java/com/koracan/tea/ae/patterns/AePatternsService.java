package com.koracan.tea.ae.patterns;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.koracan.tea.TeaMod;
import com.koracan.tea.ae.AeJson;
import com.koracan.tea.ae.AeTopologyNode;
import com.koracan.tea.ae.AeTopologyQuery;
import com.koracan.tea.core.JsonParams;
import com.koracan.tea.core.SlotSelector;
import com.koracan.tea.model.ErrorCodes;
import com.koracan.tea.model.ItemLookup;
import com.koracan.tea.model.ItemQuery;
import com.koracan.tea.model.Pos;
import com.koracan.tea.model.TeaException;
import com.koracan.tea.rpc.RpcException;

/**
 * Pure JSON-facing logic and transaction orchestration for {@code ae.providers.list}, {@code ae.patterns.list},
 * {@code ae.patterns.add} and {@code ae.patterns.remove}. All AE2 access goes through {@link AePatternAccess} so the
 * service is unit-testable with fakes.
 */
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

    // ---------------------------------------------------------------------
    // ae.providers.list
    // ---------------------------------------------------------------------

    public JsonObject providersList(JsonObject params) {
        JsonObject p = params == null ? new JsonObject() : params;
        String handle = JsonParams.requireNonEmptyString(p, "handle", "handle");
        PatternBox box = parseBox(p);
        int limit = parseLimit(p);
        int offset = parseCursor(p);

        List<PatternProviderSnapshot> providers = new ArrayList<PatternProviderSnapshot>();
        List<PatternProviderSnapshot> all = access.listProviders(handle);
        if (all != null) {
            for (PatternProviderSnapshot provider : all) {
                if (provider == null) continue;
                if (box != null && !box.contains(provider.pos)) continue;
                providers.add(provider);
            }
        }
        sortProviders(providers);

        int total = providers.size();
        int start = Math.min(offset, total);
        int end = (int) Math.min((long) total, (long) start + (long) limit);
        JsonArray array = new JsonArray();
        for (int i = start; i < end; i++) {
            array.add(providerJson(providers.get(i)));
        }
        JsonObject out = new JsonObject();
        out.add("providers", array);
        if (end < total) out.addProperty("nextCursor", String.valueOf(end));
        return out;
    }

    // ---------------------------------------------------------------------
    // ae.patterns.list
    // ---------------------------------------------------------------------

    public JsonObject patternsList(JsonObject params) {
        JsonObject p = params == null ? new JsonObject() : params;
        String handle = JsonParams.requireNonEmptyString(p, "handle", "handle");
        String providerFilter = JsonParams.optionalString(p, "provider", "provider");
        if (providerFilter != null && providerFilter.isEmpty()) {
            throw JsonParams.invalid("parameter 'provider' must not be empty");
        }
        PatternBox box = parseBox(p);
        String query = JsonParams.optionalString(p, "query", "query");
        int limit = parseLimit(p);
        int offset = parseCursor(p);

        List<PatternProviderSnapshot> providers = new ArrayList<PatternProviderSnapshot>();
        if (providerFilter != null) {
            PatternProviderSnapshot provider = access.providerInNetwork(handle, providerFilter);
            if (provider != null) providers.add(provider);
        } else {
            List<PatternProviderSnapshot> all = access.listProviders(handle);
            if (all != null) {
                for (PatternProviderSnapshot provider : all) {
                    if (provider != null) providers.add(provider);
                }
            }
        }
        sortProviders(providers);

        ItemQuery.Compiled compiledQuery = lookup.compile(query);
        List<PatternEntry> entries = new ArrayList<PatternEntry>();
        for (PatternProviderSnapshot provider : providers) {
            if (box != null && !box.contains(provider.pos)) continue;
            List<PatternSlotSnapshot> slots = new ArrayList<PatternSlotSnapshot>(provider.slots);
            Collections.sort(slots, SLOT_ORDER);
            for (PatternSlotSnapshot slot : slots) {
                if (slot == null || !slot.occupied) continue;
                PatternViewData view = slot.view == null ? PatternViewData.invalid() : slot.view;
                if (!view.matchesQueryCompiled(compiledQuery)) continue;
                entries.add(new PatternEntry(provider.node, slot.slot, view));
            }
        }

        int total = entries.size();
        int start = Math.min(offset, total);
        int end = (int) Math.min((long) total, (long) start + (long) limit);
        JsonArray array = new JsonArray();
        for (int i = start; i < end; i++) {
            PatternEntry entry = entries.get(i);
            array.add(entry.view.toJson(entry.provider, Integer.valueOf(entry.slot), lookup));
        }
        JsonObject out = new JsonObject();
        out.add("patterns", array);
        if (end < total) out.addProperty("nextCursor", String.valueOf(end));
        return out;
    }

    // ---------------------------------------------------------------------
    // ae.patterns.add
    // ---------------------------------------------------------------------

    public JsonObject patternsAdd(JsonObject params) {
        JsonObject p = params == null ? new JsonObject() : params;
        String providerNode = JsonParams.requireNonEmptyString(p, "provider", "provider");
        Integer slotParam = JsonParams.optionalInt(p, "slot", "slot");
        if (slotParam != null && slotParam.intValue() < 0) {
            throw JsonParams.invalid("parameter 'slot' must be >= 0");
        }
        boolean replace = JsonParams.optionalBoolean(p, "replace", "replace", false);
        JsonObject specJson = JsonParams.requireObject(p, "spec", "spec");
        PatternSpecData spec = PatternSpecData.parse(specJson);

        PatternProviderSnapshot before = access.resolveProvider(providerNode);
        if (before == null) {
            throw new TeaException(ErrorCodes.UNKNOWN_HANDLE, "Unknown AE pattern provider: " + providerNode);
        }
        PatternItemToken newItem = access.encodePattern(providerNode, spec);
        if (newItem == null) {
            throw new TeaException(ErrorCodes.INTERNAL, "Pattern encoding produced no item");
        }
        int slot = chooseSlot(before, slotParam);
        PatternSlotSnapshot oldSlot = before.slot(slot);
        boolean replacing = oldSlot != null && oldSlot.occupied;
        if (replacing && slotParam != null && !replace) {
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

        boolean wroteSlot = false;
        boolean consumedBlank = false;
        try {
            access.setSlot(providerNode, slot, newItem);
            wroteSlot = true;
            if (!access.isRecognized(providerNode, slot, newItem)) {
                throw new TeaException(
                    ErrorCodes.BAD_STATE,
                    "Pattern was written to slot " + slot + " but was not recognized by the provider crafting list");
            }
            if (!access.consumeBlankPattern(networkHandle)) {
                throw new TeaException(
                    ErrorCodes.BAD_STATE,
                    "Blank pattern disappeared from AE network storage during add");
            }
            consumedBlank = true;
            if (replacing) {
                if (!access.networkAccept(networkHandle, oldSlot.item)) {
                    throw new TeaException(
                        ErrorCodes.BAD_STATE,
                        "AE network storage could not accept the replaced pattern item");
                }
            }
        } catch (RuntimeException failure) {
            RuntimeException rollbackFailure = null;
            if (wroteSlot) {
                try {
                    access.setSlot(providerNode, slot, replacing ? oldSlot.item : null);
                } catch (RuntimeException rollback) {
                    rollbackFailure = rollback;
                }
            }
            if (consumedBlank) {
                try {
                    if (!access.restoreBlankPattern(networkHandle) && rollbackFailure == null) {
                        rollbackFailure = new IllegalStateException("could not restore blank pattern");
                    }
                } catch (RuntimeException rollback) {
                    if (rollbackFailure == null) rollbackFailure = rollback;
                }
            }
            throw withRollbackNote(failure, rollbackFailure);
        }

        PatternProviderSnapshot after = access.resolveProvider(providerNode);
        PatternSlotSnapshot stored = after == null ? null : after.slot(slot);
        if (stored == null || !stored.occupied || stored.view == null) {
            throw new TeaException(
                ErrorCodes.INTERNAL,
                "Pattern was written to slot " + slot + " but could not be read back");
        }
        JsonObject out = new JsonObject();
        out.addProperty("provider", before.node);
        out.addProperty("slot", slot);
        out.add("pattern", stored.view.toJson(lookup));
        return out;
    }

    private static int chooseSlot(PatternProviderSnapshot provider, Integer explicitSlot) {
        if (explicitSlot != null) {
            int slot = explicitSlot.intValue();
            if (slot >= provider.slotCount) {
                throw JsonParams.invalid("parameter 'slot' must be between 0 and " + (provider.slotCount - 1));
            }
            return slot;
        }
        for (int i = 0; i < provider.slotCount; i++) {
            PatternSlotSnapshot slot = provider.slot(i);
            if (slot == null || !slot.occupied) return i;
        }
        throw new TeaException(ErrorCodes.BAD_STATE, "Provider has no empty pattern slot");
    }

    // ---------------------------------------------------------------------
    // ae.patterns.remove
    // ---------------------------------------------------------------------

    public JsonObject patternsRemove(JsonObject params) {
        JsonObject p = params == null ? new JsonObject() : params;
        String providerNode = JsonParams.requireNonEmptyString(p, "provider", "provider");
        if (!JsonParams.has(p, "slot")) throw JsonParams.invalid("missing required parameter 'slot'");
        int slot = JsonParams.asInt(p.get("slot"), "slot");
        if (slot < 0) throw JsonParams.invalid("parameter 'slot' must be >= 0");
        JsonObject toObj = JsonParams.optionalObject(p, "to", "to");
        SlotSelector selector = toObj == null ? null : parseItemSelector(toObj, "to");

        PatternProviderSnapshot before = access.resolveProvider(providerNode);
        if (before == null) {
            throw new TeaException(ErrorCodes.UNKNOWN_HANDLE, "Unknown AE pattern provider: " + providerNode);
        }
        if (slot >= before.slotCount) {
            throw JsonParams.invalid("parameter 'slot' must be between 0 and " + (before.slotCount - 1));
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

        boolean cleared = false;
        boolean delivered = false;
        try {
            access.setSlot(providerNode, slot, null);
            cleared = true;
            if (!access.isCleared(providerNode, slot, current.item)) {
                throw new TeaException(
                    ErrorCodes.BAD_STATE,
                    "Pattern slot " + slot + " did not clear or the crafting list was not refreshed");
            }
            if (selector != null) {
                if (!access.worldAccept(selector, current.item)) {
                    throw new TeaException(ErrorCodes.BAD_STATE, "Destination could not accept the pattern item");
                }
                delivered = true;
            } else {
                if (!access.networkAccept(networkHandle, current.item)) {
                    throw new TeaException(
                        ErrorCodes.BAD_STATE,
                        "AE network storage could not accept the pattern item");
                }
                delivered = true;
            }
        } catch (RuntimeException failure) {
            RuntimeException rollbackFailure = null;
            if (cleared && !delivered) {
                try {
                    access.setSlot(providerNode, slot, current.item);
                } catch (RuntimeException rollback) {
                    rollbackFailure = rollback;
                }
            }
            throw withRollbackNote(failure, rollbackFailure);
        }

        JsonObject out = new JsonObject();
        out.add("removed", removedView.toJson(lookup));
        return out;
    }

    private static SlotSelector parseItemSelector(JsonObject obj, String path) {
        String handle = JsonParams.requireNonEmptyString(obj, "handle", path + ".handle");
        boolean hasSlot = JsonParams.has(obj, "slot");
        boolean hasPort = JsonParams.has(obj, "port");
        if (hasSlot && hasPort) {
            throw JsonParams.invalid("parameters '" + path + ".slot' and '" + path + ".port' are mutually exclusive");
        }
        if (hasPort) {
            throw JsonParams.invalid("parameter '" + path + ".port' is not supported for pattern delivery");
        }
        Integer slot = JsonParams.optionalInt(obj, "slot", path + ".slot");
        if (slot != null && slot.intValue() < 0) {
            throw JsonParams.invalid("parameter '" + path + ".slot' must be >= 0");
        }
        String role = JsonParams.optionalString(obj, "role", path + ".role");
        if (role != null && role.isEmpty()) {
            throw JsonParams.invalid("parameter '" + path + ".role' must not be empty");
        }
        String owner = JsonParams.optionalString(obj, "owner", path + ".owner");
        if (owner != null && owner.isEmpty()) {
            throw JsonParams.invalid("parameter '" + path + ".owner' must not be empty");
        }
        return new SlotSelector(handle, slot, role, owner);
    }

    // ---------------------------------------------------------------------
    // JSON / filter / paging helpers
    // ---------------------------------------------------------------------

    private static JsonObject providerJson(PatternProviderSnapshot provider) {
        JsonObject o = new JsonObject();
        o.addProperty("node", provider.node);
        o.add("pos", AeJson.pos(provider.pos == null ? new Pos(0, 0, 0, 0) : provider.pos));
        String sideName = AeTopologyNode.sideName(provider.side);
        if (sideName != null) o.addProperty("side", sideName);
        o.addProperty("type", provider.type);
        o.addProperty("name", provider.name);
        JsonObject patternSlots = new JsonObject();
        patternSlots.addProperty("size", provider.slotCount);
        patternSlots.addProperty("used", provider.usedCount());
        o.add("patternSlots", patternSlots);
        return o;
    }

    private static int parseLimit(JsonObject p) {
        Integer param = JsonParams.optionalInt(p, "limit", "limit");
        int limit = param == null ? DEFAULT_LIMIT : param.intValue();
        if (limit <= 0) throw JsonParams.invalid("parameter 'limit' must be a positive integer");
        if (limit > MAX_LIMIT) limit = MAX_LIMIT;
        return limit;
    }

    private static int parseCursor(JsonObject p) {
        String cursor = JsonParams.optionalString(p, "cursor", "cursor");
        return cursor == null ? 0 : AeTopologyQuery.parseCursor(cursor);
    }

    private static PatternBox parseBox(JsonObject p) {
        JsonObject box = JsonParams.optionalObject(p, "box", "box");
        if (box == null) return null;
        if (!JsonParams.has(box, "dim")) throw JsonParams.invalid("missing required parameter 'box.dim'");
        int dim = JsonParams.asInt(box.get("dim"), "box.dim");
        int[] min = JsonParams.requireIntArray(box, "min", "box.min", 3);
        int[] max = JsonParams.requireIntArray(box, "max", "box.max", 3);
        for (int i = 0; i < 3; i++) {
            if (min[i] > max[i]) {
                throw JsonParams.invalid("parameter 'box.min' must be <= 'box.max' on every axis");
            }
        }
        return new PatternBox(dim, min, max);
    }

    private static void sortProviders(List<PatternProviderSnapshot> providers) {
        Collections.sort(providers, PROVIDER_ORDER);
    }

    private static RuntimeException withRollbackNote(RuntimeException failure, RuntimeException rollbackFailure) {
        if (rollbackFailure == null) return failure;
        TeaMod.LOG.warn("ae patterns: rollback incomplete", rollbackFailure);
        String note = " (rollback incomplete: "
            + (rollbackFailure.getMessage() == null ? rollbackFailure.toString() : rollbackFailure.getMessage())
            + ")";
        if (failure instanceof TeaException) {
            TeaException tea = (TeaException) failure;
            String message = tea.getMessage() == null ? "error " + tea.code : tea.getMessage();
            return new TeaException(tea.code, message + note, tea);
        }
        if (failure instanceof RpcException) {
            RpcException rpc = (RpcException) failure;
            String message = rpc.getMessage() == null ? "error " + rpc.code : rpc.getMessage();
            return new RpcException(rpc.code, message + note, rpc.data);
        }
        String message = failure.getMessage() == null ? failure.toString() : failure.getMessage();
        return new TeaException(ErrorCodes.INTERNAL, "pattern operation failed: " + message + note, failure);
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

    private static final class PatternBox {

        final int dim;
        final int[] min;
        final int[] max;

        PatternBox(int dim, int[] min, int[] max) {
            this.dim = dim;
            this.min = min.clone();
            this.max = max.clone();
        }

        boolean contains(Pos pos) {
            if (pos == null || pos.dim != dim) return false;
            return pos.x >= min[0] && pos.x <= max[0]
                && pos.y >= min[1]
                && pos.y <= max[1]
                && pos.z >= min[2]
                && pos.z <= max[2];
        }
    }

    private static final class PatternEntry {

        final String provider;
        final int slot;
        final PatternViewData view;

        PatternEntry(String provider, int slot, PatternViewData view) {
            this.provider = provider;
            this.slot = slot;
            this.view = view;
        }
    }
}
