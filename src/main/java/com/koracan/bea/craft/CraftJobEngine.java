package com.koracan.bea.craft;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Optional;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;
import com.koracan.bea.model.BeaException;
import com.koracan.bea.model.ContainerAccess;
import com.koracan.bea.model.ContainerRef;
import com.koracan.bea.model.ErrorCodes;
import com.koracan.bea.model.EventSink;
import com.koracan.bea.model.ItemStackData;
import com.koracan.bea.model.MachineState;
import com.koracan.bea.model.Pos;
import com.koracan.bea.model.Roles;
import com.koracan.bea.model.SlotAccess;
import com.koracan.bea.model.WorldGateway;
import com.koracan.bea.rpc.ApiModule;
import com.koracan.bea.rpc.ApiRegistry;
import com.koracan.bea.rpc.RpcContext;
import com.koracan.bea.rpc.RpcException;
import com.koracan.bea.rpc.RpcMethod;

/**
 * Tick-driven recursive crafting job engine and {@code craft.*}/{@code job.*} JSON-RPC API module.
 *
 * <p>
 * All methods and {@link #onTick()} must run on the server tick thread. The lead wiring registers the API methods
 * through {@link #register(ApiRegistry)} and calls {@link #onTick()} from the tick queue each server tick. Job
 * execution advances at most one step/state transition per tick. Only one job is active at a time; others wait in
 * FIFO order.
 */
public final class CraftJobEngine implements ApiModule {

    public static final String STATE_QUEUED = "queued";
    public static final String STATE_RUNNING = "running";
    public static final String STATE_DONE = "done";
    public static final String STATE_FAILED = "failed";
    public static final String STATE_CANCELLED = "cancelled";

    public static final int MACHINE_START_TIMEOUT_TICKS = 200;
    public static final int MACHINE_SPACE_TIMEOUT_TICKS = 200;
    public static final int MACHINE_MIN_RUN_TIMEOUT_TICKS = 200;
    public static final int MACHINE_RUN_TIMEOUT_BASE_TICKS = 400;
    public static final int MACHINE_RUN_TIMEOUT_FACTOR = 4;

    private static final int PHASE_INIT = 0;
    private static final int PHASE_STEP = 1;
    private static final int PHASE_DELIVER = 2;

    private static final int MACHINE_FIND = 0;
    private static final int MACHINE_WAIT_START = 1;
    private static final int MACHINE_WAIT_RUN = 2;

    private final WorldGateway gateway;
    private final EventSink events;
    private final RecipeCatalog fixedCatalog;
    private final RecipeCatalogFactory catalogFactory;
    private RecipeCatalog resolvedCatalog;
    private final CraftPlanner planner;
    private final ItemDropSink dropSink;

    private final LinkedHashMap<String, Job> jobs = new LinkedHashMap<String, Job>();
    private final List<Job> queue = new ArrayList<Job>();
    private Job active;
    private int nextJobNumber = 0;

    public CraftJobEngine(WorldGateway gateway, EventSink events, RecipeCatalog catalog) {
        this(gateway, events, catalog, null, new CraftPlanner(), new WorldItemDropSink());
    }

    public CraftJobEngine(WorldGateway gateway, EventSink events, RecipeCatalog catalog, ItemDropSink dropSink) {
        this(gateway, events, catalog, null, new CraftPlanner(), dropSink);
    }

    public CraftJobEngine(WorldGateway gateway, EventSink events, RecipeCatalog catalog, CraftPlanner planner) {
        this(gateway, events, catalog, null, planner, new WorldItemDropSink());
    }

    public CraftJobEngine(WorldGateway gateway, EventSink events, RecipeCatalog catalog, CraftPlanner planner,
        ItemDropSink dropSink) {
        this(gateway, events, catalog, null, planner, dropSink);
    }

    public CraftJobEngine(WorldGateway gateway, EventSink events, RecipeCatalogFactory catalogFactory) {
        this(gateway, events, null, catalogFactory, new CraftPlanner(), new WorldItemDropSink());
    }

    public CraftJobEngine(WorldGateway gateway, EventSink events, RecipeCatalogFactory catalogFactory,
        CraftPlanner planner, ItemDropSink dropSink) {
        this(gateway, events, null, catalogFactory, planner, dropSink);
    }

    private CraftJobEngine(WorldGateway gateway, EventSink events, RecipeCatalog catalog,
        RecipeCatalogFactory catalogFactory, CraftPlanner planner, ItemDropSink dropSink) {
        if (gateway == null) throw new IllegalArgumentException("gateway must not be null");
        if (catalog == null && catalogFactory == null) {
            throw new IllegalArgumentException("catalog or catalogFactory must not be null");
        }
        this.gateway = gateway;
        this.events = events;
        this.fixedCatalog = catalog;
        this.catalogFactory = catalogFactory;
        this.planner = planner == null ? new CraftPlanner() : planner;
        this.dropSink = dropSink == null ? new WorldItemDropSink() : dropSink;
    }

    private RecipeCatalog catalog() {
        if (resolvedCatalog != null) return resolvedCatalog;
        if (fixedCatalog != null) {
            resolvedCatalog = fixedCatalog;
        } else {
            resolvedCatalog = catalogFactory.create();
            if (resolvedCatalog == null) throw new IllegalStateException("RecipeCatalogFactory returned null");
        }
        return resolvedCatalog;
    }

    @Override
    public void register(ApiRegistry registry) {
        registry.register("craft.plan", new RpcMethod() {

            @Override
            public Object invoke(JsonObject params, RpcContext ctx) {
                return handleCraftPlan(params);
            }
        });
        registry.register("craft.order", new RpcMethod() {

            @Override
            public Object invoke(JsonObject params, RpcContext ctx) {
                return handleCraftOrder(params);
            }
        });
        registry.register("job.status", new RpcMethod() {

            @Override
            public Object invoke(JsonObject params, RpcContext ctx) {
                return handleJobStatus(params);
            }
        });
        registry.register("job.list", new RpcMethod() {

            @Override
            public Object invoke(JsonObject params, RpcContext ctx) {
                return handleJobList(params);
            }
        });
        registry.register("job.cancel", new RpcMethod() {

            @Override
            public Object invoke(JsonObject params, RpcContext ctx) {
                return handleJobCancel(params);
            }
        });
    }

    // ------------------------------------------------------------------
    // RPC handlers
    // ------------------------------------------------------------------

    JsonObject handleCraftPlan(JsonObject params) {
        String query = requireString(params, "item");
        int count = requirePositiveInt(params, "count");
        RecipeCatalog cat = catalog();
        ItemStackData target = ItemResolver.resolve(query, cat.knownItems());
        StockSnapshot stock = StockAccess.buildStockSnapshot(gateway);
        CraftPlan plan = planner.plan(target, count, stock, cat);
        return plan.toJson();
    }

    JsonObject handleCraftOrder(JsonObject params) {
        String query = requireString(params, "item");
        int count = requirePositiveInt(params, "count");
        JsonObject to = requireObject(params, "to");
        String destHandle = requireString(to, "handle");
        Integer destSlot = optionalNonNegativeInt(to, "slot");

        RecipeCatalog cat = catalog();
        ItemStackData target = ItemResolver.resolve(query, cat.knownItems());
        ContainerAccess dest = openOrThrow(destHandle);
        if (destSlot != null) {
            boolean found = false;
            List<SlotAccess> slots = dest.slots();
            if (slots != null) {
                for (SlotAccess slot : slots) {
                    if (slot != null && slot.index() == destSlot.intValue()) {
                        found = true;
                        break;
                    }
                }
            }
            if (!found) {
                throw invalid("Destination slot " + destSlot + " does not exist on handle " + destHandle);
            }
        }
        Pos destPos = dest.pos();

        StockSnapshot stock = StockAccess.buildStockSnapshot(gateway);
        CraftPlan plan = planner.plan(target, count, stock, cat);
        if (!plan.feasible) {
            JsonObject data = new JsonObject();
            JsonArray missing = new JsonArray();
            for (MissingItem m : plan.missing) missing.add(m.toJson());
            data.add("missing", missing);
            throw new RpcException(
                ErrorCodes.CRAFT_FAILED,
                "Cannot craft " + describeStack(target, count) + "; missing " + describeMissing(plan.missing),
                data);
        }

        String jobId = "j" + (++nextJobNumber);
        Job job = new Job(jobId, plan, target, count, destHandle, destSlot, destPos);
        jobs.put(jobId, job);
        queue.add(job);
        publishState(job);
        JsonObject out = new JsonObject();
        out.addProperty("jobId", jobId);
        return out;
    }

    JsonObject handleJobStatus(JsonObject params) {
        String jobId = requireString(params, "jobId");
        Job job = jobs.get(jobId);
        if (job == null) throw new RpcException(ErrorCodes.NOT_FOUND, "Unknown job: " + jobId);
        return statusJson(job);
    }

    JsonObject handleJobList(JsonObject params) {
        JsonArray array = new JsonArray();
        for (Job job : jobs.values()) array.add(statusJson(job));
        JsonObject out = new JsonObject();
        out.add("jobs", array);
        if (active != null) out.addProperty("activeJobId", active.id);
        return out;
    }

    JsonObject handleJobCancel(JsonObject params) {
        String jobId = requireString(params, "jobId");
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
        JsonObject out = new JsonObject();
        out.addProperty("cancelled", cancelled);
        return out;
    }

    // ------------------------------------------------------------------
    // Tick execution
    // ------------------------------------------------------------------

    /** Advances at most one step/state transition of the active job. Call once per server tick on the tick thread. */
    public void onTick() {
        if (active == null) {
            if (queue.isEmpty()) return;
            Job next = queue.remove(0);
            active = next;
            next.state = STATE_RUNNING;
            next.phase = PHASE_INIT;
            resetMachine(next);
            publishState(next);
            return;
        }
        Job job = active;
        if (job.cancelRequested) {
            finishCancelled(job);
            return;
        }
        if (job.phase == PHASE_INIT) {
            runInitialWithdraw(job);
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

    private void runInitialWithdraw(Job job) {
        List<ItemStackData> needs = CraftPlanner.aggregateStacks(job.plan.initialStock);
        if (!needs.isEmpty()) {
            StockAccess.StockView view = StockAccess.scan(gateway);
            if (!StockAccess.withdraw(view.slots, needs)) {
                failJob(
                    job,
                    "Stock changed: missing existing stock " + describeStacks(needs)
                        + " for target "
                        + describeStack(job.target, job.count));
                return;
            }
            for (ItemStackData need : needs) {
                job.buffer.add(need);
                job.produced.add(need);
            }
        }
        job.phase = PHASE_STEP;
    }

    private void executeCurrentStep(Job job, CraftStep step) {
        if (step.recipe.isMachine()) {
            executeMachineStep(job, step);
        } else {
            executeVanillaStep(job, step);
        }
    }

    private void executeVanillaStep(Job job, CraftStep step) {
        List<ItemStackData> needs = CraftPlanner.aggregateStacks(step.consumes);
        StockSnapshot bufferCopy = job.buffer.copy();
        List<ItemStackData> worldNeeds = takeFromBufferSim(bufferCopy, needs);
        if (!worldNeeds.isEmpty()) {
            StockAccess.StockView view = StockAccess.scan(gateway);
            if (!StockAccess.withdraw(view.slots, worldNeeds)) {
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

    private void executeMachineStep(Job job, CraftStep step) {
        if (step.recipe.mapId == null || step.recipe.mapId.isEmpty()) {
            failJob(job, "Machine recipe has no recipe map id: " + step.recipe.id);
            return;
        }
        if (job.machinePhase == MACHINE_FIND) {
            prepareMachineStep(job, step);
        } else if (job.machinePhase == MACHINE_WAIT_START) {
            pollMachineStart(job, step);
        } else {
            pollMachineRun(job, step);
        }
    }

    private void prepareMachineStep(Job job, CraftStep step) {
        long now = gateway.gameTime();
        List<ItemStackData> needs = CraftPlanner.aggregateStacks(step.consumes);
        ContainerAccess chosen = null;
        boolean anyCandidate = false;
        List<ContainerRef> refs = gateway.listLoaded();
        if (refs != null) {
            for (ContainerRef ref : refs) {
                if (ref == null || !ref.isMachine()) continue;
                Optional<ContainerAccess> opt = gateway.openIfPresent(ref.handle);
                if (opt == null || !opt.isPresent()) continue;
                ContainerAccess container = opt.get();
                if (container == null) continue;
                MachineState state = container.machine();
                if (state == null || !state.formed || state.running) continue;
                List<String> maps = container.recipeMapIds();
                if (maps == null || !maps.contains(step.recipe.mapId)) continue;
                anyCandidate = true;
                StockAccess.InsertPlan plan = StockAccess.planInsert(container.slotsByRole(Roles.INPUT), needs);
                if (plan.allFit()) {
                    chosen = container;
                    break;
                }
            }
        }
        if (chosen == null) {
            if (!anyCandidate) {
                failJob(
                    job,
                    "No idle formed machine with recipe map " + step.recipe.mapId + " for recipe " + step.recipe.id);
                return;
            }
            if (job.machinePhaseStart < 0) job.machinePhaseStart = now;
            if (now - job.machinePhaseStart >= MACHINE_SPACE_TIMEOUT_TICKS) {
                failJob(
                    job,
                    "No input space in any machine with recipe map " + step.recipe.mapId
                        + " after "
                        + MACHINE_SPACE_TIMEOUT_TICKS
                        + " ticks");
                return;
            }
            return;
        }

        StockSnapshot bufferCopy = job.buffer.copy();
        List<ItemStackData> worldNeeds = takeFromBufferSim(bufferCopy, needs);
        if (!worldNeeds.isEmpty()) {
            StockAccess.StockView view = StockAccess.scan(gateway);
            if (!StockAccess.withdraw(view.slots, worldNeeds)) {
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

        // Re-plan after withdrawal: withdrawals can only free space, never consume it.
        StockAccess.InsertPlan insertPlan = StockAccess.planInsert(chosen.slotsByRole(Roles.INPUT), needs);
        if (!insertPlan.allFit()) {
            failJob(job, "Machine input slots changed while inserting ingredients for " + step.recipe.id);
            return;
        }
        insertPlan.apply();

        job.machineHandle = chosen.handle();
        job.machinePhase = MACHINE_WAIT_START;
        job.machinePhaseStart = now;
        job.machineRunStart = 0;
        job.machineStarted = false;
        job.machineExpected = new StockSnapshot();
        for (ItemStackData expected : step.produces) job.machineExpected.add(expected);
    }

    private void pollMachineStart(Job job, CraftStep step) {
        long now = gateway.gameTime();
        Optional<ContainerAccess> opt = gateway.openIfPresent(job.machineHandle);
        if (opt == null || !opt.isPresent()) {
            failJob(job, "Machine disappeared while starting: " + job.machineHandle);
            return;
        }
        ContainerAccess machine = opt.get();
        MachineState state = machine.machine();
        if (state == null) {
            failJob(job, "Machine state unavailable: " + job.machineHandle);
            return;
        }
        if (state.running) {
            job.machinePhase = MACHINE_WAIT_RUN;
            job.machineRunStart = now;
            job.machineStarted = true;
            return;
        }
        if (now - job.machinePhaseStart >= MACHINE_START_TIMEOUT_TICKS) {
            failJob(
                job,
                "Machine did not start within " + MACHINE_START_TIMEOUT_TICKS
                    + " ticks for "
                    + step.recipe.id
                    + ": "
                    + describeMachine(job.machineHandle, state));
        }
    }

    private void pollMachineRun(Job job, CraftStep step) {
        long now = gateway.gameTime();
        Optional<ContainerAccess> opt = gateway.openIfPresent(job.machineHandle);
        if (opt == null || !opt.isPresent()) {
            failJob(job, "Machine disappeared while running: " + job.machineHandle);
            return;
        }
        ContainerAccess machine = opt.get();
        MachineState state = machine.machine();
        if (state == null) {
            failJob(job, "Machine state unavailable: " + job.machineHandle);
            return;
        }
        long runTimeout = Math.max(
            MACHINE_MIN_RUN_TIMEOUT_TICKS,
            (long) step.recipe.durationTicks * MACHINE_RUN_TIMEOUT_FACTOR + MACHINE_RUN_TIMEOUT_BASE_TICKS);
        if (state.running) {
            if (now - job.machineRunStart > runTimeout) {
                failJob(
                    job,
                    "Machine run timed out after " + runTimeout
                        + " ticks for "
                        + step.recipe.id
                        + ": "
                        + describeMachine(job.machineHandle, state));
            }
            return;
        }
        extractExpectedOutputs(job, machine);
        if (job.machineExpected == null || job.machineExpected.isEmpty()) {
            completeStep(job);
            return;
        }
        if (now - job.machineRunStart > runTimeout) {
            failJob(
                job,
                "Machine finished but expected outputs are missing (" + describeStacks(job.machineExpected.entries())
                    + ") for "
                    + step.recipe.id
                    + ": "
                    + describeMachine(job.machineHandle, state));
        }
    }

    private void extractExpectedOutputs(Job job, ContainerAccess machine) {
        if (job.machineExpected == null || job.machineExpected.isEmpty()) return;
        List<SlotAccess> outputSlots = new ArrayList<SlotAccess>();
        List<SlotAccess> byRole = machine.slotsByRole(Roles.OUTPUT);
        if (byRole != null) {
            for (SlotAccess slot : byRole) {
                if (slot != null && slot.canExtract()) outputSlots.add(slot);
            }
        }
        for (ItemStackData expected : job.machineExpected.entries()) {
            int remaining = expected.count;
            for (SlotAccess slot : outputSlots) {
                if (remaining <= 0) break;
                ItemStackData current = slot.get();
                if (current == null || !current.sameItem(expected)) continue;
                int take = Math.min(remaining, current.count);
                if (take <= 0) continue;
                int left = current.count - take;
                slot.set(left <= 0 ? null : current.withCount(left));
                ItemStackData taken = current.withCount(take);
                job.buffer.add(taken);
                job.produced.add(taken);
                remaining -= take;
            }
            int extracted = expected.count - remaining;
            if (extracted > 0) job.machineExpected.takeExact(expected, extracted);
        }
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
        resetMachine(job);
    }

    private void resetMachine(Job job) {
        job.machineHandle = null;
        job.machinePhase = MACHINE_FIND;
        job.machinePhaseStart = -1;
        job.machineRunStart = 0;
        job.machineStarted = false;
        job.machineExpected = null;
    }

    private void finishDone(Job job) {
        deliverBufferBestEffort(job);
        job.resultReady = true;
        job.state = STATE_DONE;
        publishState(job);
        active = null;
        resetMachine(job);
    }

    private void finishCancelled(Job job) {
        deliverBufferBestEffort(job);
        job.resultReady = true;
        job.state = STATE_CANCELLED;
        publishState(job);
        active = null;
        resetMachine(job);
    }

    private void failJob(Job job, String error) {
        job.error = error == null ? "" : error;
        deliverBufferBestEffort(job);
        job.resultReady = true;
        job.state = STATE_FAILED;
        publishState(job);
        active = null;
        resetMachine(job);
    }

    private void deliverBufferBestEffort(Job job) {
        List<ItemStackData> entries = job.buffer.entries();
        job.buffer = new StockSnapshot();
        if (entries.isEmpty()) return;

        // Target items first, then leftovers/byproducts in buffer insertion order.
        List<ItemStackData> ordered = new ArrayList<ItemStackData>();
        for (ItemStackData stack : entries) {
            if (stack.sameItem(job.target)) ordered.add(stack);
        }
        for (ItemStackData stack : entries) {
            if (!stack.sameItem(job.target)) ordered.add(stack);
        }
        List<ItemStackData> remaining = ordered;

        // 1. Destination container (optionally a single slot).
        Optional<ContainerAccess> destOpt = gateway.openIfPresent(job.destHandle);
        if (destOpt != null && destOpt.isPresent()) {
            ContainerAccess dest = destOpt.get();
            List<SlotAccess> slots = StockAccess.destinationSlots(dest, job.destSlot);
            StockAccess.InsertPlan plan = StockAccess.planInsert(slots, remaining);
            plan.apply();
            List<ItemStackData> moved = StockAccess.subtract(remaining, plan.remaining);
            job.delivered.addAll(moved);
            remaining = plan.remaining;
        }

        // 2. Other plain containers.
        if (!remaining.isEmpty()) {
            for (ContainerAccess container : StockAccess.plainContainers(gateway)) {
                if (remaining.isEmpty()) break;
                if (container.handle() != null && container.handle()
                    .equals(job.destHandle)) continue;
                StockAccess.InsertPlan plan = StockAccess.planInsert(container.slots(), remaining);
                plan.apply();
                List<ItemStackData> moved = StockAccess.subtract(remaining, plan.remaining);
                job.delivered.addAll(moved);
                remaining = plan.remaining;
            }
        }

        // 3. Drop at the destination position.
        for (ItemStackData stack : remaining) {
            dropSink.drop(job.destPos, stack);
            job.dropped.add(stack);
        }
    }

    // ------------------------------------------------------------------
    // JSON helpers
    // ------------------------------------------------------------------

    private void publishState(Job job) {
        if (events == null) return;
        JsonObject data = new JsonObject();
        data.addProperty("jobId", job.id);
        data.addProperty("state", job.state);
        data.addProperty("item", job.itemString);
        data.addProperty("count", job.count);
        if (!job.error.isEmpty()) data.addProperty("error", job.error);
        events.publish("job.state", data);
    }

    private JsonObject statusJson(Job job) {
        JsonObject o = new JsonObject();
        o.addProperty("jobId", job.id);
        o.addProperty("state", job.state);
        o.addProperty("item", job.itemString);
        o.addProperty("count", job.count);
        JsonObject progress = new JsonObject();
        progress.addProperty("stepsDone", job.stepsDone);
        progress.addProperty("stepsTotal", job.plan.steps.size());
        if (STATE_RUNNING.equals(job.state) && job.stepIndex < job.plan.steps.size()) {
            progress.addProperty("currentStep", job.plan.steps.get(job.stepIndex).recipe.id);
        }
        o.add("progress", progress);
        if (job.resultReady) o.add("result", resultJson(job));
        if (!job.error.isEmpty()) o.addProperty("error", job.error);
        return o;
    }

    private static JsonObject resultJson(Job job) {
        JsonObject result = new JsonObject();
        result.add("delivered", CraftPlan.stacksToJson(job.delivered.entries()));
        result.add("produced", CraftPlan.stacksToJson(job.produced.entries()));
        result.add("leftoverDropped", CraftPlan.stacksToJson(job.dropped.entries()));
        return result;
    }

    private ContainerAccess openOrThrow(String handle) {
        try {
            ContainerAccess container = gateway.open(handle);
            if (container == null) {
                throw new RpcException(ErrorCodes.UNKNOWN_HANDLE, "Unknown handle: " + handle);
            }
            return container;
        } catch (BeaException e) {
            throw new RpcException(e.code, e.getMessage());
        }
    }

    private static RpcException invalid(String message) {
        return new RpcException(-32602, message);
    }

    private static JsonObject requireObject(JsonObject params, String name) {
        if (params == null) throw invalid("params object required");
        JsonElement el = params.get(name);
        if (el == null || !el.isJsonObject()) throw invalid("Parameter '" + name + "' must be an object");
        return el.getAsJsonObject();
    }

    private static String requireString(JsonObject params, String name) {
        if (params == null) throw invalid("params object required");
        JsonElement el = params.get(name);
        if (el == null || !el.isJsonPrimitive()
            || !el.getAsJsonPrimitive()
                .isString()) {
            throw invalid("Parameter '" + name + "' must be a string");
        }
        String value = el.getAsString();
        if (value.trim()
            .isEmpty()) throw invalid("Parameter '" + name + "' must not be empty");
        return value;
    }

    private static int requirePositiveInt(JsonObject params, String name) {
        int value = requireInt(params, name);
        if (value <= 0) throw invalid("Parameter '" + name + "' must be a positive integer");
        return value;
    }

    private static int requireInt(JsonObject params, String name) {
        if (params == null) throw invalid("params object required");
        JsonElement el = params.get(name);
        return parseInt(el, name);
    }

    private static Integer optionalNonNegativeInt(JsonObject params, String name) {
        if (params == null) throw invalid("params object required");
        if (!params.has(name)) return null;
        JsonElement el = params.get(name);
        if (el == null || el.isJsonNull()) return null;
        int value = parseInt(el, name);
        if (value < 0) throw invalid("Parameter '" + name + "' must be a non-negative integer");
        return value;
    }

    private static int parseInt(JsonElement el, String name) {
        if (el == null || !el.isJsonPrimitive()) throw invalid("Parameter '" + name + "' must be an integer");
        JsonPrimitive p = el.getAsJsonPrimitive();
        if (!p.isNumber()) throw invalid("Parameter '" + name + "' must be an integer");
        String raw = p.getAsString();
        long value;
        try {
            value = Long.parseLong(raw);
        } catch (NumberFormatException e) {
            throw invalid("Parameter '" + name + "' must be an integer");
        }
        if (value < Integer.MIN_VALUE || value > Integer.MAX_VALUE) {
            throw invalid("Parameter '" + name + "' is out of range");
        }
        return (int) value;
    }

    private static String itemString(ItemStackData stack) {
        return stack.meta == 0 ? stack.item : stack.item + "@" + stack.meta;
    }

    private static String describeStack(ItemStackData stack, int count) {
        return count + "x " + stack.item + (stack.meta != 0 ? "@" + stack.meta : "");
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

    private static String describeMissing(List<MissingItem> missing) {
        StringBuilder sb = new StringBuilder();
        if (missing != null) {
            boolean first = true;
            for (MissingItem item : missing) {
                if (!first) sb.append(", ");
                first = false;
                sb.append(describeStack(item.item, item.count));
            }
        }
        return sb.toString();
    }

    private static String describeMachine(String handle, MachineState state) {
        StringBuilder sb = new StringBuilder();
        sb.append("handle=")
            .append(handle)
            .append(", formed=")
            .append(state.formed)
            .append(", running=")
            .append(state.running)
            .append(", active=")
            .append(state.active)
            .append(", progress=")
            .append(state.progress)
            .append('/')
            .append(state.maxProgress);
        if (!state.error.isEmpty()) sb.append(", error=")
            .append(state.error);
        if (!state.reason.isEmpty()) sb.append(", reason=")
            .append(state.reason);
        return sb.toString();
    }

    // ------------------------------------------------------------------
    // Job state
    // ------------------------------------------------------------------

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

        String machineHandle;
        int machinePhase = MACHINE_FIND;
        long machinePhaseStart = -1;
        long machineRunStart = 0;
        boolean machineStarted = false;
        StockSnapshot machineExpected;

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
