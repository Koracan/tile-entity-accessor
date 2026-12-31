package com.koracan.tea.craft;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Optional;

import com.koracan.tea.model.ContainerAccess;
import com.koracan.tea.model.ErrorCodes;
import com.koracan.tea.model.EventSink;
import com.koracan.tea.model.ItemLookup;
import com.koracan.tea.model.ItemQueryText;
import com.koracan.tea.model.ItemStackData;
import com.koracan.tea.model.Pos;
import com.koracan.tea.model.SlotAccess;
import com.koracan.tea.model.TeaException;
import com.koracan.tea.model.WorldGateway;
import com.koracan.tea.rpc.RpcException;
import com.koracan.tea.world.WriteTransaction;
import com.koracan.tea.world.WriteTransactionException;

public final class CraftJobEngine {

    public static final String STATE_QUEUED = "queued";
    public static final String STATE_RUNNING = "running";
    public static final String STATE_DONE = "done";
    public static final String STATE_FAILED = "failed";
    public static final String STATE_CANCELLED = "cancelled";

    private static final int PHASE_INIT = 0;
    private static final int PHASE_STEP = 1;
    private static final int PHASE_DELIVER = 2;

    private final WorldGateway gateway;
    private final JobStateListener listener;
    private final RecipePool pool;
    private final CraftPlanner planner;
    private final ItemDropSink dropSink;
    private final ItemLookup lookup;

    private final LinkedHashMap<String, Job> jobs = new LinkedHashMap<String, Job>();
    private final List<Job> queue = new ArrayList<Job>();
    private Job active;
    private int nextJobNumber = 0;

    public CraftJobEngine(WorldGateway gateway, EventSink events, RecipePool pool, ItemLookup lookup) {
        this(gateway, events, pool, new CraftPlanner(lookup), new WorldItemDropSink(), lookup);
    }

    public CraftJobEngine(WorldGateway gateway, EventSink events, RecipePool pool, CraftPlanner planner,
        ItemDropSink dropSink, ItemLookup lookup) {
        if (gateway == null) throw new IllegalArgumentException("gateway must not be null");
        if (pool == null) throw new IllegalArgumentException("pool must not be null");
        this.gateway = gateway;
        this.listener = new EventSinkJobStateListener(events);
        this.pool = pool;
        this.lookup = lookup == null ? ItemLookup.empty() : lookup;
        this.planner = planner == null ? new CraftPlanner(this.lookup) : planner;
        this.dropSink = dropSink == null ? new WorldItemDropSink() : dropSink;
    }

    private ItemStackData resolvePoolTarget(ItemQueryText query) {
        RecipeCatalog favorites = pool.catalog();
        try {
            return lookup.resolveKnownItem(query, favorites.knownItems());
        } catch (RpcException e) {
            if (e.code == ErrorCodes.NOT_FOUND) {
                throw new RpcException(
                    ErrorCodes.NOT_FOUND,
                    "No crafting-table recipe in the favorite recipe pool produces item matching '" + query.external()
                        + "'. Use recipe.find and recipe.pool.add first.");
            }
            throw e;
        }
    }

    public CraftPlan plan(CraftRequests.Plan request) {
        ItemStackData target = resolvePoolTarget(request.item);
        StockSnapshot stock = StockAccess.buildStockSnapshot(gateway);
        return planner.plan(target, request.count, stock, pool.catalog());
    }

    public CraftResults.Order order(CraftRequests.Order request) {
        ItemStackData target = resolvePoolTarget(request.item);
        ContainerAccess dest = openOrThrow(request.destinationHandle);
        if (request.destinationSlot != null) {
            boolean found = false;
            List<SlotAccess> slots = dest.slots();
            if (slots != null) {
                for (SlotAccess slot : slots) {
                    if (slot != null && slot.index() == request.destinationSlot.intValue()) {
                        found = true;
                        break;
                    }
                }
            }
            if (!found) {
                throw ErrorCodes.invalidParams(
                    "Destination slot " + request.destinationSlot
                        + " does not exist on handle "
                        + request.destinationHandle);
            }
        }
        Pos destPos = dest.pos();
        StockSnapshot stock = StockAccess.buildStockSnapshot(gateway);
        CraftPlan plan = planner.plan(target, request.count, stock, pool.catalog());
        if (!plan.feasible) return new CraftResults.Order(null, plan);

        String jobId = "j" + (++nextJobNumber);
        Job job = new Job(
            jobId,
            plan,
            target,
            request.count,
            request.destinationHandle,
            request.destinationSlot,
            destPos);
        jobs.put(jobId, job);
        queue.add(job);
        publishState(job);
        return new CraftResults.Order(jobId, plan);
    }

    public CraftResults.JobStatus status(String jobId) {
        Job job = jobs.get(jobId);
        if (job == null) throw new RpcException(ErrorCodes.NOT_FOUND, "Unknown job: " + jobId);
        return toStatus(job);
    }

    public CraftResults.JobList list() {
        List<CraftResults.JobStatus> statuses = new ArrayList<CraftResults.JobStatus>();
        for (Job job : jobs.values()) statuses.add(toStatus(job));
        return new CraftResults.JobList(statuses, active == null ? null : active.id);
    }

    public CraftResults.JobCancel cancel(String jobId) {
        Job job = jobs.get(jobId);
        if (job == null) throw new RpcException(ErrorCodes.NOT_FOUND, "Unknown job: " + jobId);
        boolean cancelled = false;
        if (STATE_QUEUED.equals(job.state)) {
            queue.remove(job);
            job.state = STATE_CANCELLED;
            job.resultReady = true;
            publishState(job);
            cancelled = true;
        } else if (STATE_RUNNING.equals(job.state)) {
            job.cancelRequested = true;
            cancelled = true;
        }
        return new CraftResults.JobCancel(cancelled);
    }

    public void onTick() {
        if (active == null) {
            if (queue.isEmpty()) return;
            Job next = queue.remove(0);
            active = next;
            next.state = STATE_RUNNING;
            next.phase = PHASE_INIT;
            publishState(next);
            return;
        }
        Job job = active;
        if (job.cancelRequested) {
            finishCancelled(job);
            return;
        }
        if (job.phase == PHASE_INIT) {
            job.phase = PHASE_STEP;
            return;
        }
        if (job.phase == PHASE_STEP) {
            if (job.stepIndex >= job.plan.steps.size()) {
                job.phase = PHASE_DELIVER;
                return;
            }
            executeCurrentStep(job, job.plan.steps.get(job.stepIndex));
            return;
        }
        if (job.phase == PHASE_DELIVER) {
            finishDone(job);
        }
    }

    private void executeCurrentStep(Job job, CraftStep step) {
        if (step.recipe.isMachine()) {
            failJob(
                job,
                "Machine recipes are not supported; crafting is limited to crafting-table recipes: " + step.recipe.id);
            return;
        }
        executeVanillaStep(job, step);
    }

    private void executeVanillaStep(Job job, CraftStep step) {
        List<ItemStackData> needs = CraftPlanner.aggregateStacks(step.consumes);
        StockSnapshot bufferCopy = job.buffer.copy();
        List<ItemStackData> worldNeeds = takeFromBufferSim(bufferCopy, needs);
        if (!worldNeeds.isEmpty()) {
            List<StockAccess.SlotRef> slots = StockAccess.eligibleSlots(gateway);
            boolean withdrawn;
            try {
                try (WriteTransaction transaction = new WriteTransaction()) {
                    withdrawn = StockAccess.withdraw(transaction, slots, worldNeeds);
                    if (withdrawn) transaction.commit();
                }
            } catch (WriteTransactionException failure) {
                failJob(
                    job,
                    failure.toTeaException(ErrorCodes.INTERNAL, "Inventory write failed")
                        .getMessage());
                return;
            }
            if (!withdrawn) {
                failJob(
                    job,
                    "Missing ingredients for " + step.recipe.id
                        + ": need "
                        + describeStacks(worldNeeds)
                        + " but stock changed");
                return;
            }
        }
        job.buffer = bufferCopy;
        for (ItemStackData produce : step.produces) {
            job.buffer.add(produce);
            job.produced.add(produce);
        }
        completeStep(job);
    }

    private static List<ItemStackData> takeFromBufferSim(StockSnapshot buffer, List<ItemStackData> needs) {
        List<ItemStackData> worldNeeds = new ArrayList<ItemStackData>();
        for (ItemStackData need : needs) {
            if (need == null || need.count <= 0) continue;
            int taken = buffer.takeExact(need, need.count);
            int remaining = need.count - taken;
            if (remaining > 0) worldNeeds.add(need.withCount(remaining));
        }
        return worldNeeds;
    }

    private void completeStep(Job job) {
        job.stepsDone++;
        job.stepIndex++;
    }

    private void finishDone(Job job) {
        deliverBufferBestEffort(job);
        job.resultReady = true;
        job.state = STATE_DONE;
        publishState(job);
        active = null;
    }

    private void finishCancelled(Job job) {
        deliverBufferBestEffort(job);
        job.resultReady = true;
        job.state = STATE_CANCELLED;
        publishState(job);
        active = null;
    }

    private void failJob(Job job, String error) {
        job.error = error == null ? "" : error;
        deliverBufferBestEffort(job);
        job.resultReady = true;
        job.state = STATE_FAILED;
        publishState(job);
        active = null;
    }

    private void deliverBufferBestEffort(Job job) {
        List<ItemStackData> entries = job.buffer.entries();
        job.buffer = new StockSnapshot();
        if (entries.isEmpty()) return;

        List<ItemStackData> ordered = new ArrayList<ItemStackData>();
        for (ItemStackData stack : entries) {
            if (stack.sameItem(job.target)) ordered.add(stack);
        }
        for (ItemStackData stack : entries) {
            if (!stack.sameItem(job.target)) ordered.add(stack);
        }
        List<ItemStackData> remaining = ordered;

        try {
            try (WriteTransaction transaction = new WriteTransaction()) {
                Optional<ContainerAccess> destOpt = gateway.openIfPresent(job.destHandle);
                if (destOpt != null && destOpt.isPresent()) {
                    ContainerAccess dest = destOpt.get();
                    List<SlotAccess> slots = StockAccess.destinationSlots(dest, job.destSlot);
                    StockAccess.InsertPlan plan = StockAccess.planInsert(slots, remaining);
                    plan.apply(transaction);
                    List<ItemStackData> moved = StockAccess.subtract(remaining, plan.remaining);
                    job.delivered.addAll(moved);
                    remaining = plan.remaining;
                }
                if (!remaining.isEmpty()) {
                    for (ContainerAccess container : StockAccess.plainContainers(gateway, job.destHandle)) {
                        if (remaining.isEmpty()) break;
                        StockAccess.InsertPlan plan = StockAccess.planInsert(container.slots(), remaining);
                        plan.apply(transaction);
                        List<ItemStackData> moved = StockAccess.subtract(remaining, plan.remaining);
                        job.delivered.addAll(moved);
                        remaining = plan.remaining;
                    }
                }
                transaction.commit();
            }
        } catch (WriteTransactionException failure) {
            String message = failure.toTeaException(ErrorCodes.INTERNAL, "Delivery write failed")
                .getMessage();
            job.error = job.error.isEmpty() ? message : job.error + "; " + message;
            job.delivered.clear();
            remaining = ordered;
        }

        for (ItemStackData stack : remaining) {
            dropSink.drop(job.destPos, stack);
            job.dropped.add(stack);
        }
    }

    private void publishState(Job job) {
        if (listener != null) listener.onJobState(job.id, job.state, job.itemString, job.count, job.error);
    }

    private CraftResults.JobStatus toStatus(Job job) {
        String currentStep = null;
        if (STATE_RUNNING.equals(job.state) && job.stepIndex < job.plan.steps.size()) {
            currentStep = job.plan.steps.get(job.stepIndex).recipe.id;
        }
        List<ItemStackData> delivered = job.resultReady ? job.delivered.entries()
            : Collections.<ItemStackData>emptyList();
        List<ItemStackData> produced = job.resultReady ? job.produced.entries()
            : Collections.<ItemStackData>emptyList();
        List<ItemStackData> dropped = job.resultReady ? job.dropped.entries() : Collections.<ItemStackData>emptyList();
        return new CraftResults.JobStatus(
            job.id,
            job.state,
            job.itemString,
            job.count,
            job.stepsDone,
            job.plan.steps.size(),
            currentStep,
            job.resultReady,
            delivered,
            produced,
            dropped,
            job.error);
    }

    private ContainerAccess openOrThrow(String handle) {
        try {
            ContainerAccess container = gateway.open(handle);
            if (container == null) {
                throw new RpcException(ErrorCodes.UNKNOWN_HANDLE, "Unknown handle: " + handle);
            }
            return container;
        } catch (TeaException e) {
            throw new RpcException(e.code, e.getMessage());
        }
    }

    private static String itemString(ItemStackData stack) {
        return ItemLookup.formatItem(stack.item, stack.meta);
    }

    private static String describeStack(ItemStackData stack, int count) {
        return count + "x " + ItemLookup.formatItem(stack.item, stack.meta);
    }

    private static String describeStacks(List<ItemStackData> stacks) {
        StringBuilder sb = new StringBuilder();
        if (stacks != null) {
            boolean first = true;
            for (ItemStackData stack : stacks) {
                if (!first) sb.append(", ");
                first = false;
                sb.append(describeStack(stack, stack.count));
            }
        }
        return sb.toString();
    }

    private static final class Job {

        final String id;
        final CraftPlan plan;
        final ItemStackData target;
        final int count;
        final String itemString;
        final String destHandle;
        final Integer destSlot;
        final Pos destPos;

        String state = STATE_QUEUED;
        String error = "";
        boolean cancelRequested = false;
        boolean resultReady = false;

        int phase = PHASE_INIT;
        int stepIndex = 0;
        int stepsDone = 0;

        StockSnapshot buffer = new StockSnapshot();
        final StockSnapshot produced = new StockSnapshot();
        final StockSnapshot delivered = new StockSnapshot();
        final StockSnapshot dropped = new StockSnapshot();

        Job(String id, CraftPlan plan, ItemStackData target, int count, String destHandle, Integer destSlot,
            Pos destPos) {
            this.id = id;
            this.plan = plan;
            this.target = target;
            this.count = count;
            this.itemString = itemString(target);
            this.destHandle = destHandle;
            this.destSlot = destSlot;
            this.destPos = destPos;
        }
    }
}
