package com.koracan.tea.ae.storage;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.koracan.tea.ae.AeResourceViews;
import com.koracan.tea.ae.AeStoredResource;
import com.koracan.tea.core.FluidSelector;
import com.koracan.tea.core.JsonParams;
import com.koracan.tea.core.SlotSelector;
import com.koracan.tea.core.TransferService;
import com.koracan.tea.model.ContainerAccess;
import com.koracan.tea.model.ErrorCodes;
import com.koracan.tea.model.FluidPortAccess;
import com.koracan.tea.model.FluidStackData;
import com.koracan.tea.model.ItemLookup;
import com.koracan.tea.model.ItemStackData;
import com.koracan.tea.model.Roles;
import com.koracan.tea.model.SlotAccess;
import com.koracan.tea.model.TeaException;
import com.koracan.tea.model.WorldGateway;

/**
 * Pure logic for {@code ae.storage.extract} and {@code ae.storage.inject} (items and fluids). World mutations go
 * through existing slot/fluid-port selections, AE mutations go through {@link AeStorageAccess}, and every apply phase
 * simulates first and compensates/rolls back on failure so no resource is silently duplicated or destroyed.
 */
public final class AeStorageMoveService {

    private final AeStorageAccess access;
    private final WorldGateway gateway;
    private final ItemLookup lookup;

    public AeStorageMoveService(AeStorageAccess access, WorldGateway gateway, ItemLookup lookup) {
        if (access == null) throw new IllegalArgumentException("access must not be null");
        if (gateway == null) throw new IllegalArgumentException("gateway must not be null");
        this.access = access;
        this.gateway = gateway;
        this.lookup = lookup == null ? ItemLookup.empty() : lookup;
    }

    // ---------------------------------------------------------------------
    // extract: AE storage -> world container
    // ---------------------------------------------------------------------

    public JsonObject extract(JsonObject params) {
        JsonObject p = params == null ? new JsonObject() : params;
        String handle = JsonParams.requireNonEmptyString(p, "handle", "handle");
        JsonObject resourceObj = JsonParams.requireObject(p, "resource", "resource");
        AeStorageKey key = AeStorageKey.fromNormalized(AeResourceViews.parseKey(resourceObj, "resource", lookup));
        long count = parseCount(p);
        SelectSpec toSpec = parseSelect(p, "to");
        final SlotSelector itemTo;
        final FluidSelector fluidTo;
        if (key.isItem()) {
            itemTo = itemSelector(toSpec, "to");
            fluidTo = null;
        } else {
            itemTo = null;
            fluidTo = fluidSelector(toSpec, "to");
        }
        boolean dryRun = JsonParams.optionalBoolean(p, "dryRun", "dryRun", false);

        access.checkNetwork(handle);
        AeStoredResource available = access.simulateExtract(handle, key, count);
        long availableCount = available == null || available.count <= 0 ? 0L : Math.min(available.count, count);
        ContainerAccess destination = gateway.open(toSpec.handle);
        if (key.isItem()) {
            List<SlotAccess> slots = dedupeSlots(TransferService.selectSlots(destination, itemTo));
            if (availableCount <= 0 || available.item == null) return result(0L, dryRun);
            return extractItems(handle, available, availableCount, slots, dryRun);
        }
        List<FluidPortAccess> ports = dedupeFluidPorts(TransferService.selectFluidPorts(destination, fluidTo));
        if (availableCount <= 0 || available.fluid == null) return result(0L, dryRun);
        return extractFluids(handle, available, availableCount, ports, dryRun);
    }

    private JsonObject extractItems(String handle, AeStoredResource available, long availableCount,
        List<SlotAccess> targets, boolean dryRun) {
        SlotPlan plan = planSlotInsert(targets, available.item, availableCount);
        long planned = plan.total;
        if (dryRun) return result(planned, true);
        if (planned <= 0) return result(0L, false);

        AeStoredResource extracted = access.extract(handle, available, planned);
        long actual = extracted == null ? 0L : clamp(extracted.count, 0L, planned);
        if (actual <= 0) return result(0L, false);
        ItemStackData prototype = extracted.item != null ? extracted.item : available.item;
        SlotPlan appliedPlan = actual == planned ? plan : planSlotInsert(targets, prototype, actual);

        List<SlotChange> written = new ArrayList<SlotChange>();
        SlotChange failedChange = null;
        RuntimeException failure = null;
        for (SlotChange change : appliedPlan.changes) {
            try {
                change.slot.set(change.target);
                written.add(change);
            } catch (RuntimeException ex) {
                failure = ex;
                failedChange = change;
                break;
            }
        }
        if (failure == null) return result(actual, false);

        RuntimeException rollbackFailure = null;
        if (failedChange != null) {
            try {
                failedChange.slot.set(failedChange.initial);
            } catch (RuntimeException ex) {
                rollbackFailure = ex;
            }
        }
        for (int i = written.size() - 1; i >= 0; i--) {
            SlotChange change = written.get(i);
            try {
                change.slot.set(change.initial);
            } catch (RuntimeException ex) {
                if (rollbackFailure == null) rollbackFailure = ex;
            }
        }
        long inWorld = inWorldDelta(appliedPlan.changes, prototype, actual);
        long toRestore = clamp(actual - inWorld, 0L, actual);
        String note = restoreToAe(handle, extracted, toRestore, "items");
        if (rollbackFailure != null) {
            note = appendNote(note, "world rollback incomplete: " + message(rollbackFailure));
        }
        throw applyFailure(failure, note);
    }

    private JsonObject extractFluids(String handle, AeStoredResource available, long availableCount,
        List<FluidPortAccess> targets, boolean dryRun) {
        FluidPlan plan = planFluidInsert(targets, available.fluid, availableCount);
        long planned = plan.total;
        if (dryRun) return result(planned, true);
        if (planned <= 0) return result(0L, false);

        AeStoredResource extracted = access.extract(handle, available, planned);
        long actual = extracted == null ? 0L : clamp(extracted.count, 0L, planned);
        if (actual <= 0) return result(0L, false);
        FluidStackData prototype = extracted.fluid != null ? extracted.fluid : available.fluid;
        List<FluidAlloc> allocations = actual == planned ? plan.allocations
            : truncateFluidPlan(plan.allocations, actual);

        List<FluidFill> filled = new ArrayList<FluidFill>();
        long remaining = actual;
        RuntimeException failure = null;
        for (FluidAlloc alloc : allocations) {
            if (remaining <= 0) break;
            int want = (int) Math.min((long) alloc.amount, remaining);
            if (want <= 0) continue;
            int accepted;
            try {
                accepted = clamp(alloc.port.fill(prototype.withAmount(want), false), 0, want);
            } catch (RuntimeException ex) {
                failure = ex;
                break;
            }
            if (accepted > 0) {
                filled.add(new FluidFill(alloc.port, accepted));
                remaining -= accepted;
            }
        }
        if (failure == null) {
            long moved = actual - remaining;
            if (remaining > 0) {
                long restored;
                try {
                    restored = clamp(access.inject(handle, extracted, remaining), 0L, remaining);
                } catch (RuntimeException ex) {
                    throw applyFailure(
                        ex,
                        "could not restore " + remaining + " mB of " + prototype.fluid + " to AE storage");
                }
                if (restored < remaining) {
                    throw new TeaException(
                        ErrorCodes.INTERNAL,
                        "could not restore " + (remaining - restored) + " mB of " + prototype.fluid + " to AE storage");
                }
            }
            return result(moved, false);
        }

        long drainedBack = 0L;
        long totalFilled = 0L;
        RuntimeException rollbackFailure = null;
        for (int i = filled.size() - 1; i >= 0; i--) {
            FluidFill fill = filled.get(i);
            totalFilled += fill.amount;
            try {
                FluidStackData back = normalizeFluid(fill.port.drain(fill.amount, false));
                if (back == null || back.amount <= 0 || !back.sameFluid(prototype)) {
                    if (rollbackFailure == null) {
                        rollbackFailure = new IllegalStateException(
                            "could not drain back " + fill.amount + " mB of " + prototype.fluid);
                    }
                    continue;
                }
                int drained = Math.min(back.amount, fill.amount);
                if (back.amount > drained) fillBackQuietly(fill.port, back.withAmount(back.amount - drained));
                drainedBack += drained;
            } catch (RuntimeException ex) {
                if (rollbackFailure == null) rollbackFailure = ex;
            }
        }
        long inWorld = Math.max(0L, totalFilled - drainedBack);
        long toRestore = clamp(actual - inWorld, 0L, actual);
        String note = restoreToAe(handle, extracted, toRestore, "mB of " + prototype.fluid);
        if (rollbackFailure != null) {
            note = appendNote(note, "world rollback incomplete: " + message(rollbackFailure));
        }
        throw applyFailure(failure, note);
    }

    private String restoreToAe(String handle, AeStoredResource extracted, long toRestore, String unit) {
        if (toRestore <= 0 || extracted == null) return "";
        try {
            long restored = clamp(access.inject(handle, extracted, toRestore), 0L, toRestore);
            if (restored < toRestore) {
                return "could not restore " + (toRestore - restored) + " " + unit + " to AE storage";
            }
            return "";
        } catch (RuntimeException ex) {
            return "could not restore " + toRestore + " " + unit + " to AE storage: " + message(ex);
        }
    }

    // ---------------------------------------------------------------------
    // inject: world container -> AE storage
    // ---------------------------------------------------------------------

    public JsonObject inject(JsonObject params) {
        JsonObject p = params == null ? new JsonObject() : params;
        String handle = JsonParams.requireNonEmptyString(p, "handle", "handle");
        SelectSpec fromSpec = parseSelect(p, "from");
        AeStorageKey key = null;
        if (JsonParams.has(p, "resource")) {
            JsonObject resourceObj = JsonParams.requireObject(p, "resource", "resource");
            key = AeStorageKey.fromNormalized(AeResourceViews.parseKey(resourceObj, "resource", lookup));
        }
        long count = parseCount(p);
        boolean dryRun = JsonParams.optionalBoolean(p, "dryRun", "dryRun", false);

        final SlotSelector itemFrom;
        final FluidSelector fluidFrom;
        if (key != null) {
            if (key.isItem()) {
                itemFrom = itemSelector(fromSpec, "from");
                fluidFrom = null;
            } else {
                itemFrom = null;
                fluidFrom = fluidSelector(fromSpec, "from");
            }
        } else if (fromSpec.port != null) {
            itemFrom = null;
            fluidFrom = fluidSelector(fromSpec, "from");
        } else if (fromSpec.slot != null) {
            itemFrom = itemSelector(fromSpec, "from");
            fluidFrom = null;
        } else if (fromSpec.owner != null) {
            itemFrom = itemSelector(fromSpec, "from");
            fluidFrom = null;
        } else {
            itemFrom = new SlotSelector(fromSpec.handle, null, fromSpec.role);
            fluidFrom = new FluidSelector(fromSpec.handle, null, fromSpec.role);
        }

        access.checkNetwork(handle);
        ContainerAccess source = gateway.open(fromSpec.handle);
        boolean itemChannel;
        if (key != null) {
            itemChannel = key.isItem();
        } else if (fromSpec.port != null) {
            itemChannel = false;
        } else if (fromSpec.slot != null) {
            itemChannel = true;
        } else if (fromSpec.owner != null) {
            itemChannel = true;
        } else {
            itemChannel = hasSelectableSlots(source, fromSpec.role);
            if (!itemChannel) itemChannel = !hasSelectableFluidPorts(source, fromSpec.role);
        }
        if (itemChannel) {
            List<SlotAccess> slots = dedupeSlots(TransferService.selectSlots(source, itemFrom));
            return injectItems(handle, key, slots, count, dryRun);
        }
        List<FluidPortAccess> ports = dedupeFluidPorts(TransferService.selectFluidPorts(source, fluidFrom));
        return injectFluids(handle, key, ports, count, dryRun);
    }

    private JsonObject injectItems(String handle, AeStorageKey key, List<SlotAccess> slots, long count,
        boolean dryRun) {
        List<ItemInjectPlan> plans = new ArrayList<ItemInjectPlan>();
        long budget = count;
        for (SlotAccess slot : slots) {
            if (budget <= 0) break;
            if (!canExtract(slot)) continue;
            ItemStackData current = safeSlotGet(slot);
            if (current == null || current.count <= 0) continue;
            if (key != null && !key.matches(current)) continue;
            int want = (int) Math.min((long) current.count, budget);
            if (want <= 0) continue;
            AeStoredResource candidate = AeStoredResource.item(current.withCount(want), want, false);
            long accepted = clamp(access.simulateInject(handle, candidate, want), 0L, want);
            if (accepted <= 0) continue;
            plans.add(new ItemInjectPlan(slot, current, (int) accepted, candidate));
            budget -= accepted;
        }
        long planned = 0L;
        for (ItemInjectPlan plan : plans) planned += plan.take;
        if (dryRun) return result(planned, true);
        if (planned <= 0) return result(0L, false);

        List<ItemInjected> injected = new ArrayList<ItemInjected>();
        long injectedTotal = 0L;
        RuntimeException failure = null;
        for (ItemInjectPlan plan : plans) {
            long accepted;
            try {
                accepted = clamp(access.inject(handle, plan.candidate, plan.take), 0L, plan.take);
            } catch (RuntimeException ex) {
                failure = ex;
                break;
            }
            if (accepted > 0) {
                injected.add(new ItemInjected(plan, (int) accepted));
                injectedTotal += accepted;
            }
        }
        if (failure != null) {
            String note = extractBackItems(handle, injected, null);
            throw applyFailure(failure, note);
        }
        if (injectedTotal <= 0) return result(0L, false);

        List<SlotRemoval> removals = new ArrayList<SlotRemoval>();
        RuntimeException worldFailure = null;
        for (ItemInjected app : injected) {
            SlotAccess slot = app.plan.slot;
            ItemStackData live;
            try {
                live = slot.get();
            } catch (RuntimeException ex) {
                worldFailure = ex;
                break;
            }
            if (live == null || live.count < app.accepted || !live.sameItem(app.plan.initial)) {
                worldFailure = new IllegalStateException("source slot changed while injecting");
                break;
            }
            ItemStackData after = live.count == app.accepted ? null : live.withCount(live.count - app.accepted);
            SlotRemoval removal = new SlotRemoval(slot, live, after);
            try {
                slot.set(after);
                removals.add(removal);
            } catch (RuntimeException ex) {
                RuntimeException rollbackFailure = null;
                try {
                    slot.set(live);
                } catch (RuntimeException rollbackEx) {
                    rollbackFailure = rollbackEx;
                }
                for (int i = removals.size() - 1; i >= 0; i--) {
                    SlotRemoval done = removals.get(i);
                    try {
                        done.slot.set(done.initial);
                    } catch (RuntimeException rollbackEx) {
                        if (rollbackFailure == null) rollbackFailure = rollbackEx;
                    }
                }
                List<SlotRemoval> attempted = new ArrayList<SlotRemoval>(removals);
                attempted.add(removal);
                String note = extractBackItems(handle, injected, missingItemsByKey(attempted));
                if (rollbackFailure != null) {
                    note = appendNote(note, "world rollback incomplete: " + message(rollbackFailure));
                }
                throw applyFailure(ex, note);
            }
        }
        if (worldFailure != null) {
            for (int i = removals.size() - 1; i >= 0; i--) {
                SlotRemoval done = removals.get(i);
                try {
                    done.slot.set(done.initial);
                } catch (RuntimeException ignored) {
                    // rollback completeness reported below through missingFromSlots
                }
            }
            String note = extractBackItems(handle, injected, missingItemsByKey(removals));
            throw applyFailure(worldFailure, note);
        }
        return result(injectedTotal, false);
    }

    private JsonObject injectFluids(String handle, AeStorageKey key, List<FluidPortAccess> ports, long count,
        boolean dryRun) {
        List<FluidInjectPlan> plans = new ArrayList<FluidInjectPlan>();
        long budget = count;
        for (FluidPortAccess port : ports) {
            if (budget <= 0) break;
            if (!canExtract(port)) continue;
            FluidStackData current = safePortGet(port);
            if (current == null || current.amount <= 0) continue;
            if (key != null && !key.matches(current)) continue;
            int want = (int) Math.min((long) current.amount, budget);
            if (want <= 0) continue;
            FluidStackData simulatedDrain = simulateDrain(port, want);
            if (simulatedDrain == null || simulatedDrain.amount <= 0 || !simulatedDrain.sameFluid(current)) {
                continue;
            }
            int available = Math.min(simulatedDrain.amount, want);
            if (available <= 0) continue;
            AeStoredResource candidate = AeStoredResource.fluid(current.withAmount(available), available, false);
            long accepted = clamp(access.simulateInject(handle, candidate, available), 0L, available);
            if (accepted <= 0) continue;
            plans.add(new FluidInjectPlan(port, current, (int) accepted, candidate));
            budget -= accepted;
        }
        long planned = 0L;
        for (FluidInjectPlan plan : plans) planned += plan.take;
        if (dryRun) return result(planned, true);
        if (planned <= 0) return result(0L, false);

        List<FluidInjected> injected = new ArrayList<FluidInjected>();
        long injectedTotal = 0L;
        RuntimeException failure = null;
        for (FluidInjectPlan plan : plans) {
            long accepted;
            try {
                accepted = clamp(access.inject(handle, plan.candidate, plan.take), 0L, plan.take);
            } catch (RuntimeException ex) {
                failure = ex;
                break;
            }
            if (accepted > 0) {
                injected.add(new FluidInjected(plan, (int) accepted));
                injectedTotal += accepted;
            }
        }
        if (failure != null) {
            String note = extractBackFluids(handle, injected, null);
            throw applyFailure(failure, note);
        }
        if (injectedTotal <= 0) return result(0L, false);

        List<FluidDrained> drained = new ArrayList<FluidDrained>();
        RuntimeException worldFailure = null;
        for (FluidInjected app : injected) {
            FluidPortAccess port = app.plan.port;
            int want = app.accepted;
            FluidStackData out;
            try {
                out = normalizeFluid(port.drain(want, false));
            } catch (RuntimeException ex) {
                worldFailure = ex;
                break;
            }
            if (out == null || out.amount <= 0 || !out.sameFluid(app.plan.fluid)) {
                if (out != null && out.amount > 0 && !out.sameFluid(app.plan.fluid)) fillBackQuietly(port, out);
                worldFailure = new IllegalStateException(
                    "fluid port did not drain " + want + " mB of " + app.plan.fluid.fluid);
                break;
            }
            int got = Math.min(out.amount, want);
            if (out.amount > got) fillBackQuietly(port, out.withAmount(out.amount - got));
            drained.add(new FluidDrained(port, app.plan.fluid, got));
            if (got < want) {
                worldFailure = new IllegalStateException(
                    "fluid port drained only " + got + " of " + want + " mB of " + app.plan.fluid.fluid);
                break;
            }
        }
        if (worldFailure != null) {
            RuntimeException rollbackFailure = null;
            Map<String, Long> missingByKey = new LinkedHashMap<String, Long>();
            for (int i = drained.size() - 1; i >= 0; i--) {
                FluidDrained d = drained.get(i);
                int accepted;
                try {
                    accepted = clamp(d.port.fill(d.fluid.withAmount(d.amount), false), 0, d.amount);
                } catch (RuntimeException ex) {
                    accepted = 0;
                    if (rollbackFailure == null) rollbackFailure = ex;
                }
                int missing = Math.max(0, d.amount - accepted);
                if (missing > 0) {
                    String fluidKey = AeResourceViews.key(d.fluid);
                    Long existing = missingByKey.get(fluidKey);
                    missingByKey.put(fluidKey, Long.valueOf((existing == null ? 0L : existing.longValue()) + missing));
                    if (rollbackFailure == null) {
                        rollbackFailure = new IllegalStateException(
                            "could not restore " + missing + " mB of " + d.fluid.fluid);
                    }
                }
            }
            String note = extractBackFluids(handle, injected, missingByKey);
            if (rollbackFailure != null) {
                note = appendNote(note, "world rollback incomplete: " + message(rollbackFailure));
            }
            throw applyFailure(worldFailure, note);
        }
        return result(injectedTotal, false);
    }

    // ---------------------------------------------------------------------
    // World plan helpers
    // ---------------------------------------------------------------------

    private static SlotPlan planSlotInsert(List<SlotAccess> targets, ItemStackData prototype, long budget) {
        List<SlotChange> changes = new ArrayList<SlotChange>();
        long remaining = Math.max(0L, budget);
        long total = 0L;
        for (SlotAccess slot : targets) {
            if (remaining <= 0) break;
            if (slot == null) continue;
            boolean canInsert;
            int capacity;
            try {
                canInsert = slot.canInsert();
                capacity = slot.capacity();
            } catch (RuntimeException ex) {
                continue;
            }
            if (!canInsert || capacity <= 0) continue;
            ItemStackData current = safeSlotGet(slot);
            long space;
            if (current == null || current.count <= 0) {
                space = capacity;
            } else if (current.sameItem(prototype)) {
                space = (long) capacity - (long) current.count;
            } else {
                continue;
            }
            if (space <= 0) continue;
            long put = Math.min(space, remaining);
            if (put > Integer.MAX_VALUE) put = Integer.MAX_VALUE;
            if (put <= 0) continue;
            int putInt = (int) put;
            int newCount = (current == null || current.count <= 0) ? putInt : current.count + putInt;
            ItemStackData target = current == null || current.count <= 0 ? prototype.withCount(newCount)
                : current.withCount(newCount);
            changes.add(new SlotChange(slot, current, target));
            total += putInt;
            remaining -= putInt;
        }
        return new SlotPlan(changes, total);
    }

    private static FluidPlan planFluidInsert(List<FluidPortAccess> targets, FluidStackData prototype, long budget) {
        List<FluidAlloc> allocations = new ArrayList<FluidAlloc>();
        long remaining = Math.max(0L, budget);
        long total = 0L;
        for (FluidPortAccess port : targets) {
            if (remaining <= 0) break;
            if (port == null || !canInsert(port)) continue;
            int capacity;
            try {
                capacity = port.capacity();
            } catch (RuntimeException ex) {
                capacity = 0;
            }
            if (capacity <= 0) continue;
            FluidStackData current = safePortGet(port);
            if (current != null && current.amount > 0 && !current.sameFluid(prototype)) continue;
            long used = current == null ? 0L : Math.max(0L, current.amount);
            long space = (long) capacity - used;
            if (space <= 0) continue;
            long proposeLong = Math.min(space, remaining);
            if (proposeLong <= 0) continue;
            int propose = (int) Math.min(proposeLong, (long) Integer.MAX_VALUE);
            if (propose <= 0) continue;
            int accepted = simulateFill(port, prototype.withAmount(propose));
            accepted = clamp(accepted, 0, propose);
            if (accepted <= 0) continue;
            allocations.add(new FluidAlloc(port, accepted));
            total += accepted;
            remaining -= accepted;
        }
        return new FluidPlan(allocations, total);
    }

    private static List<FluidAlloc> truncateFluidPlan(List<FluidAlloc> plan, long amount) {
        List<FluidAlloc> out = new ArrayList<FluidAlloc>();
        long remaining = Math.max(0L, amount);
        for (FluidAlloc alloc : plan) {
            if (remaining <= 0) break;
            int take = (int) Math.min((long) alloc.amount, remaining);
            if (take <= 0) continue;
            out.add(new FluidAlloc(alloc.port, take));
            remaining -= take;
        }
        return out;
    }

    private static long inWorldDelta(List<SlotChange> changes, ItemStackData prototype, long cap) {
        long delta = 0L;
        for (SlotChange change : changes) {
            ItemStackData live;
            try {
                live = change.slot.get();
            } catch (RuntimeException ex) {
                live = change.target;
            }
            delta += matchingCount(live, prototype) - matchingCount(change.initial, prototype);
        }
        return clamp(delta, 0L, cap);
    }

    private static Map<String, Long> missingItemsByKey(List<SlotRemoval> removals) {
        Map<String, Long> missing = new LinkedHashMap<String, Long>();
        for (SlotRemoval removal : removals) {
            if (removal.initial == null) continue;
            int before = Math.max(0, removal.initial.count);
            int after = removal.after == null ? 0 : Math.max(0, removal.after.count);
            long removed = (long) before - (long) after;
            if (removed <= 0) continue;
            ItemStackData live;
            try {
                live = removal.slot.get();
            } catch (RuntimeException ex) {
                live = removal.after;
            }
            int liveCount = 0;
            if (live != null && live.sameItem(removal.initial)) liveCount = Math.max(0, live.count);
            long stillMissing = Math.min(removed, Math.max(0L, (long) before - (long) liveCount));
            if (stillMissing <= 0) continue;
            String key = AeResourceViews.key(removal.initial);
            Long existing = missing.get(key);
            missing.put(key, Long.valueOf((existing == null ? 0L : existing.longValue()) + stillMissing));
        }
        return missing;
    }

    private static long matchingCount(ItemStackData stack, ItemStackData prototype) {
        if (stack == null || prototype == null || stack.count <= 0) return 0L;
        return stack.sameItem(prototype) ? stack.count : 0L;
    }

    // ---------------------------------------------------------------------
    // AE compensation helpers
    // ---------------------------------------------------------------------

    private String extractBackItems(String handle, List<ItemInjected> injected, Map<String, Long> keepByKey) {
        Map<String, Long> keep = new LinkedHashMap<String, Long>();
        if (keepByKey != null) keep.putAll(keepByKey);
        long shortage = 0L;
        List<String> notes = new ArrayList<String>();
        for (int i = injected.size() - 1; i >= 0; i--) {
            ItemInjected app = injected.get(i);
            String key = AeResourceViews.key(app.plan.candidate.item);
            long keepFor = keep.containsKey(key) ? keep.get(key)
                .longValue() : 0L;
            long useKeep = Math.min((long) app.accepted, keepFor);
            if (useKeep > 0) keep.put(key, Long.valueOf(Math.max(0L, keepFor - useKeep)));
            long want = (long) app.accepted - useKeep;
            if (want <= 0) continue;
            try {
                AeStoredResource out = access.extract(handle, app.plan.candidate, want);
                long got = out == null ? 0L : clamp(out.count, 0L, want);
                shortage += want - got;
            } catch (RuntimeException ex) {
                notes.add("could not restore items from AE storage: " + message(ex));
                shortage += want;
            }
        }
        if (shortage > 0) notes.add("could not restore " + shortage + " items from AE storage");
        return joinNotes(notes);
    }

    private String extractBackFluids(String handle, List<FluidInjected> injected, Map<String, Long> keepByKey) {
        Map<String, Long> keep = new LinkedHashMap<String, Long>();
        if (keepByKey != null) keep.putAll(keepByKey);
        long shortage = 0L;
        List<String> notes = new ArrayList<String>();
        for (int i = injected.size() - 1; i >= 0; i--) {
            FluidInjected app = injected.get(i);
            String key = AeResourceViews.key(app.plan.candidate.fluid);
            long keepFor = keep.containsKey(key) ? keep.get(key)
                .longValue() : 0L;
            long useKeep = Math.min((long) app.accepted, keepFor);
            if (useKeep > 0) keep.put(key, Long.valueOf(Math.max(0L, keepFor - useKeep)));
            long want = (long) app.accepted - useKeep;
            if (want <= 0) continue;
            try {
                AeStoredResource out = access.extract(handle, app.plan.candidate, want);
                long got = out == null ? 0L : clamp(out.count, 0L, want);
                shortage += want - got;
            } catch (RuntimeException ex) {
                notes.add("could not restore fluid to AE storage: " + message(ex));
                shortage += want;
            }
        }
        if (shortage > 0) notes.add("could not restore " + shortage + " mB from AE storage");
        return joinNotes(notes);
    }

    // ---------------------------------------------------------------------
    // Selections and safe port/slot access
    // ---------------------------------------------------------------------

    private static List<SlotAccess> dedupeSlots(List<SlotAccess> slots) {
        List<SlotAccess> out = new ArrayList<SlotAccess>();
        if (slots == null) return out;
        Map<String, SlotAccess> seen = new LinkedHashMap<String, SlotAccess>();
        for (SlotAccess slot : slots) {
            if (slot == null) continue;
            String key = slotKey(slot);
            if (seen.containsKey(key)) continue;
            seen.put(key, slot);
            out.add(slot);
        }
        return out;
    }

    private static List<FluidPortAccess> dedupeFluidPorts(List<FluidPortAccess> ports) {
        List<FluidPortAccess> out = new ArrayList<FluidPortAccess>();
        if (ports == null) return out;
        Map<String, FluidPortAccess> seen = new LinkedHashMap<String, FluidPortAccess>();
        for (FluidPortAccess port : ports) {
            if (port == null) continue;
            String key = fluidPortKey(port);
            if (seen.containsKey(key)) continue;
            seen.put(key, port);
            out.add(port);
        }
        return out;
    }

    private static String slotKey(SlotAccess slot) {
        String owner;
        try {
            owner = slot.ownerHandle();
        } catch (RuntimeException ex) {
            owner = "";
        }
        int index;
        try {
            index = slot.index();
        } catch (RuntimeException ex) {
            index = -1;
        }
        return (owner == null ? "" : owner) + '\u0000' + index;
    }

    private static String fluidPortKey(FluidPortAccess port) {
        String owner;
        try {
            owner = port.ownerHandle();
        } catch (RuntimeException ex) {
            owner = "";
        }
        int index;
        try {
            index = port.index();
        } catch (RuntimeException ex) {
            index = -1;
        }
        return (owner == null ? "" : owner) + '\u0000' + index;
    }

    private static boolean canInsert(SlotAccess slot) {
        try {
            return slot.canInsert();
        } catch (RuntimeException ex) {
            return false;
        }
    }

    private static boolean canExtract(SlotAccess slot) {
        try {
            return slot.canExtract();
        } catch (RuntimeException ex) {
            return false;
        }
    }

    private static boolean canInsert(FluidPortAccess port) {
        try {
            return port.canInsert();
        } catch (RuntimeException ex) {
            return false;
        }
    }

    private static boolean canExtract(FluidPortAccess port) {
        try {
            return port.canExtract();
        } catch (RuntimeException ex) {
            return false;
        }
    }

    private static ItemStackData safeSlotGet(SlotAccess slot) {
        if (slot == null) return null;
        try {
            ItemStackData stack = slot.get();
            return stack == null || stack.count <= 0 ? null : stack;
        } catch (RuntimeException ex) {
            return null;
        }
    }

    private static FluidStackData normalizeFluid(FluidStackData data) {
        if (data == null || data.amount <= 0) return null;
        if (data.fluid == null || data.fluid.isEmpty()) return null;
        return data;
    }

    private static FluidStackData safePortGet(FluidPortAccess port) {
        if (port == null) return null;
        try {
            return normalizeFluid(port.get());
        } catch (RuntimeException ex) {
            return null;
        }
    }

    private static FluidStackData simulateDrain(FluidPortAccess port, int amount) {
        if (port == null || amount <= 0) return null;
        try {
            return normalizeFluid(port.drain(amount, true));
        } catch (RuntimeException ex) {
            return null;
        }
    }

    private static int simulateFill(FluidPortAccess port, FluidStackData fluid) {
        if (port == null || fluid == null || fluid.amount <= 0) return 0;
        try {
            int accepted = port.fill(fluid, true);
            return Math.max(0, Math.min(accepted, fluid.amount));
        } catch (RuntimeException ex) {
            return 0;
        }
    }

    private static void fillBackQuietly(FluidPortAccess port, FluidStackData fluid) {
        if (port == null || fluid == null || fluid.amount <= 0) return;
        try {
            port.fill(fluid, false);
        } catch (RuntimeException ignored) {
            // best effort; the caller reports any resulting conservation note
        }
    }

    private static boolean hasSelectableSlots(ContainerAccess container, String role) {
        try {
            String effective = role == null || role.isEmpty() ? Roles.ALL : role;
            List<SlotAccess> slots = container.slotsByRole(effective);
            return slots != null && !slots.isEmpty();
        } catch (RuntimeException ex) {
            return false;
        }
    }

    private static boolean hasSelectableFluidPorts(ContainerAccess container, String role) {
        try {
            String effective = role == null || role.isEmpty() ? Roles.ALL : role;
            List<FluidPortAccess> ports = container.fluidPortsByRole(effective);
            return ports != null && !ports.isEmpty();
        } catch (RuntimeException ex) {
            return false;
        }
    }

    // ---------------------------------------------------------------------
    // Parameter parsing
    // ---------------------------------------------------------------------

    private static long parseCount(JsonObject params) {
        if (!JsonParams.has(params, "count")) return Long.MAX_VALUE;
        JsonElement element = params.get("count");
        if (element.isJsonPrimitive() && element.getAsJsonPrimitive()
            .isString()) {
            if ("max".equals(element.getAsString())) return Long.MAX_VALUE;
            throw JsonParams.invalid("parameter 'count' must be a positive integer or \"max\"");
        }
        if (element.isJsonPrimitive() && element.getAsJsonPrimitive()
            .isNumber()) {
            long value = JsonParams.asLong(element, "count");
            if (value <= 0) throw JsonParams.invalid("parameter 'count' must be a positive integer or \"max\"");
            return value;
        }
        throw JsonParams.invalid("parameter 'count' must be a positive integer or \"max\"");
    }

    private static SelectSpec parseSelect(JsonObject params, String key) {
        JsonObject obj = JsonParams.requireObject(params, key, key);
        String handle = JsonParams.requireNonEmptyString(obj, "handle", key + ".handle");
        boolean hasSlot = JsonParams.has(obj, "slot");
        boolean hasPort = JsonParams.has(obj, "port");
        if (hasSlot && hasPort) {
            throw JsonParams.invalid("parameters '" + key + ".slot' and '" + key + ".port' are mutually exclusive");
        }
        Integer slot = JsonParams.optionalInt(obj, "slot", key + ".slot");
        if (slot != null && slot.intValue() < 0) {
            throw JsonParams.invalid("parameter '" + key + ".slot' must be >= 0");
        }
        Integer port = JsonParams.optionalInt(obj, "port", key + ".port");
        if (port != null && port.intValue() < 0) {
            throw JsonParams.invalid("parameter '" + key + ".port' must be >= 0");
        }
        String role = JsonParams.optionalString(obj, "role", key + ".role");
        if (role != null && role.isEmpty()) {
            throw JsonParams.invalid("parameter '" + key + ".role' must not be empty");
        }
        String owner = JsonParams.optionalString(obj, "owner", key + ".owner");
        if (owner != null && owner.isEmpty()) {
            throw JsonParams.invalid("parameter '" + key + ".owner' must not be empty");
        }
        return new SelectSpec(handle, slot, port, role, owner);
    }

    private static SlotSelector itemSelector(SelectSpec select, String key) {
        if (select.port != null) {
            throw JsonParams.invalid("parameter '" + key + ".port' is only supported for fluid resources");
        }
        return new SlotSelector(select.handle, select.slot, select.role, select.owner);
    }

    private static FluidSelector fluidSelector(SelectSpec select, String key) {
        if (select.slot != null) {
            throw JsonParams.invalid("parameter '" + key + ".slot' is only supported for item resources");
        }
        if (select.owner != null) {
            throw JsonParams.invalid("parameter '" + key + ".owner' is only supported for item resources");
        }
        return new FluidSelector(select.handle, select.port, select.role);
    }

    // ---------------------------------------------------------------------
    // Small helpers and data holders
    // ---------------------------------------------------------------------

    private static JsonObject result(long moved, boolean dryRun) {
        JsonObject out = new JsonObject();
        out.addProperty("moved", Math.max(0L, moved));
        out.addProperty("dryRun", dryRun);
        return out;
    }

    private static long clamp(long value, long min, long max) {
        if (value < min) return min;
        if (value > max) return max;
        return value;
    }

    private static int clamp(int value, int min, int max) {
        if (value < min) return min;
        if (value > max) return max;
        return value;
    }

    private static String message(Throwable t) {
        if (t == null) return "unknown error";
        String message = t.getMessage();
        return message == null || message.isEmpty() ? t.toString() : message;
    }

    private static String appendNote(String existing, String note) {
        if (existing == null || existing.isEmpty()) return note;
        if (note == null || note.isEmpty()) return existing;
        return existing + "; " + note;
    }

    private static String joinNotes(List<String> notes) {
        String out = "";
        for (String note : notes) out = appendNote(out, note);
        return out;
    }

    private static RuntimeException applyFailure(RuntimeException failure, String note) {
        String base = message(failure);
        String message = note == null || note.isEmpty() ? base : base + " (" + note + ")";
        if (failure instanceof TeaException) {
            TeaException tea = (TeaException) failure;
            return new TeaException(tea.code, message, tea);
        }
        return new TeaException(ErrorCodes.INTERNAL, "storage move failed: " + message, failure);
    }

    private static final class SelectSpec {

        final String handle;
        final Integer slot;
        final Integer port;
        final String role;
        final String owner;

        SelectSpec(String handle, Integer slot, Integer port, String role, String owner) {
            this.handle = handle;
            this.slot = slot;
            this.port = port;
            this.role = role;
            this.owner = owner;
        }
    }

    private static final class SlotPlan {

        final List<SlotChange> changes;
        final long total;

        SlotPlan(List<SlotChange> changes, long total) {
            this.changes = changes;
            this.total = total;
        }
    }

    private static final class SlotChange {

        final SlotAccess slot;
        final ItemStackData initial;
        final ItemStackData target;

        SlotChange(SlotAccess slot, ItemStackData initial, ItemStackData target) {
            this.slot = slot;
            this.initial = initial;
            this.target = target;
        }
    }

    private static final class SlotRemoval {

        final SlotAccess slot;
        final ItemStackData initial;
        final ItemStackData after;

        SlotRemoval(SlotAccess slot, ItemStackData initial, ItemStackData after) {
            this.slot = slot;
            this.initial = initial;
            this.after = after;
        }
    }

    private static final class FluidPlan {

        final List<FluidAlloc> allocations;
        final long total;

        FluidPlan(List<FluidAlloc> allocations, long total) {
            this.allocations = allocations;
            this.total = total;
        }
    }

    private static final class FluidAlloc {

        final FluidPortAccess port;
        final int amount;

        FluidAlloc(FluidPortAccess port, int amount) {
            this.port = port;
            this.amount = amount;
        }
    }

    private static final class FluidFill {

        final FluidPortAccess port;
        final int amount;

        FluidFill(FluidPortAccess port, int amount) {
            this.port = port;
            this.amount = amount;
        }
    }

    private static final class ItemInjectPlan {

        final SlotAccess slot;
        final ItemStackData initial;
        final int take;
        final AeStoredResource candidate;

        ItemInjectPlan(SlotAccess slot, ItemStackData initial, int take, AeStoredResource candidate) {
            this.slot = slot;
            this.initial = initial;
            this.take = take;
            this.candidate = candidate;
        }
    }

    private static final class ItemInjected {

        final ItemInjectPlan plan;
        final int accepted;

        ItemInjected(ItemInjectPlan plan, int accepted) {
            this.plan = plan;
            this.accepted = accepted;
        }
    }

    private static final class FluidInjectPlan {

        final FluidPortAccess port;
        final FluidStackData fluid;
        final int take;
        final AeStoredResource candidate;

        FluidInjectPlan(FluidPortAccess port, FluidStackData fluid, int take, AeStoredResource candidate) {
            this.port = port;
            this.fluid = fluid;
            this.take = take;
            this.candidate = candidate;
        }
    }

    private static final class FluidInjected {

        final FluidInjectPlan plan;
        final int accepted;

        FluidInjected(FluidInjectPlan plan, int accepted) {
            this.plan = plan;
            this.accepted = accepted;
        }
    }

    private static final class FluidDrained {

        final FluidPortAccess port;
        final FluidStackData fluid;
        final int amount;

        FluidDrained(FluidPortAccess port, FluidStackData fluid, int amount) {
            this.port = port;
            this.fluid = fluid;
            this.amount = amount;
        }
    }
}
