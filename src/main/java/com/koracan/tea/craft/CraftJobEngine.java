package com.koracan.tea.craft;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Optional;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;
import com.koracan.tea.core.JsonParams;
import com.koracan.tea.core.SlotSelector;
import com.koracan.tea.model.ContainerAccess;
import com.koracan.tea.model.ErrorCodes;
import com.koracan.tea.model.EventSink;
import com.koracan.tea.model.FluidStackData;
import com.koracan.tea.model.ItemAliases;
import com.koracan.tea.model.ItemNameIndex;
import com.koracan.tea.model.ItemQuery;
import com.koracan.tea.model.ItemStackData;
import com.koracan.tea.model.OreDictionaryLookup;
import com.koracan.tea.model.Pos;
import com.koracan.tea.model.SlotAccess;
import com.koracan.tea.model.TeaException;
import com.koracan.tea.model.WorldGateway;
import com.koracan.tea.rpc.ApiModule;
import com.koracan.tea.rpc.ApiRegistry;
import com.koracan.tea.rpc.RpcContext;
import com.koracan.tea.rpc.RpcException;
import com.koracan.tea.rpc.RpcMethod;

/**
 * Tick-driven recursive crafting job engine and the {@code craft.*}/{@code job.*}/{@code recipe.*} JSON-RPC API
 * module.
 *
 * <p>
 * Recursive crafting is restricted to crafting-table recipes that the user explicitly favorited in the
 * {@link RecipePool}; the global recipe catalog passed as {@code lookupCatalog} is only used by the recipe/pool
 * inspection methods. Machine automation is intentionally out of scope. All methods and {@link #onTick()} must run on
 * the server tick thread. Job execution advances at most one step/state transition per tick. Only one job is active at
 * a time; others wait in FIFO order.
 */
public final class CraftJobEngine implements ApiModule {

    public static final String STATE_QUEUED = "queued";
    public static final String STATE_RUNNING = "running";
    public static final String STATE_DONE = "done";
    public static final String STATE_FAILED = "failed";
    public static final String STATE_CANCELLED = "cancelled";

    private static final int PHASE_INIT = 0;
    private static final int PHASE_STEP = 1;
    private static final int PHASE_DELIVER = 2;

    private static final int DEFAULT_RECIPE_FIND_LIMIT = 50;
    private static final int MAX_RECIPE_FIND_LIMIT = 200;
    private static final String DIRECTION_PRODUCES = "produces";
    private static final String DIRECTION_USES = "uses";

    private final WorldGateway gateway;
    private final EventSink events;
    private final RecipeCatalog lookupCatalog;
    private final RecipePool pool;
    private final CraftPlanner planner;
    private final ItemDropSink dropSink;
    private final ToolRedemptionService toolRedemption;

    private final LinkedHashMap<String, Job> jobs = new LinkedHashMap<String, Job>();
    private final List<Job> queue = new ArrayList<Job>();
    private Job active;
    private int nextJobNumber = 0;

    public CraftJobEngine(WorldGateway gateway, EventSink events, RecipeCatalog lookupCatalog, RecipePool pool) {
        this(gateway, events, lookupCatalog, pool, new CraftPlanner(), new WorldItemDropSink());
    }

    public CraftJobEngine(WorldGateway gateway, EventSink events, RecipeCatalog lookupCatalog, RecipePool pool,
        CraftPlanner planner, ItemDropSink dropSink) {
        if (gateway == null) throw new IllegalArgumentException("gateway must not be null");
        if (lookupCatalog == null) throw new IllegalArgumentException("lookupCatalog must not be null");
        if (pool == null) throw new IllegalArgumentException("pool must not be null");
        this.gateway = gateway;
        this.events = events;
        this.lookupCatalog = lookupCatalog;
        this.pool = pool;
        this.planner = planner == null ? new CraftPlanner() : planner;
        this.dropSink = dropSink == null ? new WorldItemDropSink() : dropSink;
        this.toolRedemption = new ToolRedemptionService(this.gateway);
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
        registry.register("recipe.find", new RpcMethod() {

            @Override
            public Object invoke(JsonObject params, RpcContext ctx) {
                return handleRecipeFind(params);
            }
        });
        registry.register("recipe.get", new RpcMethod() {

            @Override
            public Object invoke(JsonObject params, RpcContext ctx) {
                return handleRecipeGet(params);
            }
        });
        registry.register("recipe.pool.list", new RpcMethod() {

            @Override
            public Object invoke(JsonObject params, RpcContext ctx) {
                return handlePoolList(params);
            }
        });
        registry.register("recipe.pool.add", new RpcMethod() {

            @Override
            public Object invoke(JsonObject params, RpcContext ctx) {
                return handlePoolAdd(params);
            }
        });
        registry.register("recipe.pool.remove", new RpcMethod() {

            @Override
            public Object invoke(JsonObject params, RpcContext ctx) {
                return handlePoolRemove(params);
            }
        });
        registry.register("recipe.pool.clear", new RpcMethod() {

            @Override
            public Object invoke(JsonObject params, RpcContext ctx) {
                return handlePoolClear(params);
            }
        });
        registry.register("recipe.pool.reload", new RpcMethod() {

            @Override
            public Object invoke(JsonObject params, RpcContext ctx) {
                return handlePoolReload(params);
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
        registry.register("tool.redeem", new RpcMethod() {

            @Override
            public Object invoke(JsonObject params, RpcContext ctx) {
                return handleToolRedeem(params);
            }
        });
    }

    // ------------------------------------------------------------------
    // Recipe / pool RPC handlers
    // ------------------------------------------------------------------

    JsonObject handleRecipeFind(JsonObject params) {
        String query = requireString(params, "item");
        int limit = optionalPositiveInt(params, "limit", DEFAULT_RECIPE_FIND_LIMIT);
        if (limit > MAX_RECIPE_FIND_LIMIT) limit = MAX_RECIPE_FIND_LIMIT;
        String direction = optionalString(params, "direction", DIRECTION_PRODUCES);
        if (!DIRECTION_PRODUCES.equals(direction) && !DIRECTION_USES.equals(direction)) {
            throw invalid("Parameter 'direction' must be '" + DIRECTION_PRODUCES + "' or '" + DIRECTION_USES + "'");
        }
        String kind = optionalString(params, "kind", null);
        if (kind != null && !RecipeDef.KIND_VANILLA.equals(kind) && !RecipeDef.KIND_MACHINE.equals(kind)) {
            throw invalid(
                "Parameter 'kind' must be '" + RecipeDef.KIND_VANILLA + "' or '" + RecipeDef.KIND_MACHINE + "'");
        }
        String mapId = optionalString(params, "mapId", null);
        boolean uses = DIRECTION_USES.equals(direction);

        ItemQuery.Compiled compiledQuery = ItemQuery.compile(query);
        LinkedHashMap<String, RecipeDef> found = new LinkedHashMap<String, RecipeDef>();
        List<ItemStackData> matching = lookupCatalog.matchingPrototypes(compiledQuery, uses);
        if (matching != null) {
            if (uses) {
                List<RecipeDef> recipes = lookupCatalog.recipesUsingPrototypes(matching);
                if (recipes != null) {
                    for (RecipeDef recipe : recipes) {
                        if (recipe == null || !matchesRecipeFilter(recipe, kind, mapId)) continue;
                        if (!found.containsKey(recipe.id)) found.put(recipe.id, recipe);
                    }
                }
            } else {
                for (ItemStackData proto : matching) {
                    if (proto == null) continue;
                    List<RecipeDef> recipes = lookupCatalog.recipesFor(proto);
                    if (recipes == null) continue;
                    for (RecipeDef recipe : recipes) {
                        if (recipe == null || !matchesRecipeFilter(recipe, kind, mapId)) continue;
                        if (!found.containsKey(recipe.id)) found.put(recipe.id, recipe);
                    }
                }
            }
        }
        if (uses) {
            String oreQuery = ItemAliases.expandQuery(query);
            String canonicalOre = OreDictionaryLookup.current()
                .canonicalOreName(oreQuery);
            if (canonicalOre != null) {
                List<RecipeDef> oreRecipes = lookupCatalog.recipesUsingOre(canonicalOre);
                if (oreRecipes != null) {
                    for (RecipeDef recipe : oreRecipes) {
                        if (recipe == null || !matchesRecipeFilter(recipe, kind, mapId)) continue;
                        if (!found.containsKey(recipe.id)) found.put(recipe.id, recipe);
                    }
                }
            }
        }

        JsonArray recipes = new JsonArray();
        int emitted = 0;
        for (RecipeDef recipe : found.values()) {
            if (emitted >= limit) break;
            recipes.add(recipeJson(recipe));
            emitted++;
        }
        JsonObject out = new JsonObject();
        out.add("recipes", recipes);
        out.addProperty("total", found.size());
        out.addProperty("limit", limit);
        return out;
    }

    private static boolean matchesRecipeFilter(RecipeDef recipe, String kind, String mapId) {
        if (kind != null && !kind.equals(recipe.kind)) return false;
        if (mapId != null && !mapId.equals(recipe.mapId)) return false;
        return true;
    }

    JsonObject handleRecipeGet(JsonObject params) {
        String recipeId = requireString(params, "recipeId");
        RecipeDef recipe = lookupCatalog.recipeById(recipeId);
        if (recipe == null) throw new RpcException(ErrorCodes.NOT_FOUND, "Unknown recipe id: " + recipeId);
        return recipeJson(recipe);
    }

    JsonObject handlePoolList(JsonObject params) {
        JsonArray recipes = new JsonArray();
        for (RecipeDef recipe : pool.resolvedRecipes()) recipes.add(recipeJson(recipe));
        JsonArray unresolved = new JsonArray();
        for (String id : pool.unresolvedIds()) unresolved.add(new JsonPrimitive(id));
        JsonObject out = new JsonObject();
        out.add("recipes", recipes);
        out.add("unresolved", unresolved);
        return out;
    }

    JsonObject handlePoolAdd(JsonObject params) {
        String recipeId = requireString(params, "recipeId");
        RecipeDef recipe = lookupCatalog.recipeById(recipeId);
        if (recipe == null) throw new RpcException(ErrorCodes.NOT_FOUND, "Unknown recipe id: " + recipeId);
        boolean added = pool.add(recipeId);
        JsonObject out = new JsonObject();
        out.addProperty("recipeId", recipeId);
        out.addProperty("added", added);
        out.addProperty("favorite", true);
        return out;
    }

    JsonObject handlePoolRemove(JsonObject params) {
        String recipeId = requireString(params, "recipeId");
        boolean removed = pool.remove(recipeId);
        JsonObject out = new JsonObject();
        out.addProperty("recipeId", recipeId);
        out.addProperty("removed", removed);
        return out;
    }

    JsonObject handlePoolClear(JsonObject params) {
        JsonObject out = new JsonObject();
        out.addProperty("removed", pool.clear());
        return out;
    }

    JsonObject handlePoolReload(JsonObject params) {
        pool.reload();
        JsonArray unresolved = new JsonArray();
        for (String id : pool.unresolvedIds()) unresolved.add(new JsonPrimitive(id));
        JsonObject out = new JsonObject();
        out.addProperty(
            "count",
            pool.ids()
                .size());
        out.add("unresolved", unresolved);
        return out;
    }

    // ------------------------------------------------------------------
    // Craft / job RPC handlers
    // ------------------------------------------------------------------

    private ItemStackData resolvePoolTarget(String query) {
        RecipeCatalog favorites = pool.catalog();
        try {
            return ItemResolver.resolve(query, favorites.knownItems());
        } catch (RpcException e) {
            if (e.code == ErrorCodes.NOT_FOUND) {
                throw new RpcException(
                    ErrorCodes.NOT_FOUND,
                    "No crafting-table recipe in the favorite recipe pool produces item matching '"
                        + ItemAliases.abbreviateQuery(query)
                        + "'. Use recipe.find and recipe.pool.add first.");
            }
            throw e;
        }
    }

    JsonObject handleCraftPlan(JsonObject params) {
        String query = requireString(params, "item");
        int count = requirePositiveInt(params, "count");
        ItemStackData target = resolvePoolTarget(query);
        StockSnapshot stock = StockAccess.buildStockSnapshot(gateway);
        CraftPlan plan = planner.plan(target, count, stock, pool.catalog());
        return plan.toJson();
    }

    JsonObject handleCraftOrder(JsonObject params) {
        String query = requireString(params, "item");
        int count = requirePositiveInt(params, "count");
        JsonObject to = requireObject(params, "to");
        String destHandle = requireString(to, "handle");
        Integer destSlot = optionalNonNegativeInt(to, "slot");

        ItemStackData target = resolvePoolTarget(query);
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
        CraftPlan plan = planner.plan(target, count, stock, pool.catalog());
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

    JsonObject handleToolRedeem(JsonObject params) {
        JsonObject p = params == null ? new JsonObject() : params;
        SlotSelector from = parseToolSlotSelector(p, "from");
        if (from.slot == null) {
            throw JsonParams.invalid("parameter 'from.slot' is required for tool redemption");
        }
        SlotSelector to = JsonParams.has(p, "to") ? parseToolSlotSelector(p, "to") : null;
        boolean dryRun = JsonParams.optionalBoolean(p, "dryRun", "dryRun", false);
        try {
            return toolRedemption.redeem(from, to, dryRun)
                .toJson();
        } catch (TeaException e) {
            throw new RpcException(e.code, e.getMessage());
        }
    }

    private static SlotSelector parseToolSlotSelector(JsonObject params, String key) {
        JsonObject obj = JsonParams.requireObject(params, key, key);
        String handle = JsonParams.requireNonEmptyString(obj, "handle", key + ".handle");
        if (JsonParams.has(obj, "port")) {
            throw JsonParams.invalid("parameter '" + key + ".port' is not supported for tool redemption");
        }
        Integer slot = JsonParams.optionalInt(obj, "slot", key + ".slot");
        if (slot != null && slot.intValue() < 0) {
            throw JsonParams.invalid("parameter '" + key + ".slot' must be >= 0");
        }
        String role = JsonParams.optionalString(obj, "role", key + ".role");
        if (role != null && role.isEmpty()) {
            throw JsonParams.invalid("parameter '" + key + ".role' must not be empty");
        }
        String owner = JsonParams.optionalString(obj, "owner", key + ".owner");
        if (owner != null && owner.isEmpty()) {
            throw JsonParams.invalid("parameter '" + key + ".owner' must not be empty");
        }
        return new SlotSelector(handle, slot, role, owner);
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
            List<StockAccess.SlotRef> slots = StockAccess.eligibleSlots(gateway);
            List<ItemStackData> withdrawn = StockAccess.withdrawDetailed(slots, needs);
            if (withdrawn == null) {
                failJob(
                    job,
                    "Stock changed: missing existing stock " + describeStacks(needs)
                        + " for target "
                        + describeStack(job.target, job.count));
                return;
            }
            for (ItemStackData stack : withdrawn) {
                job.buffer.add(stack);
                job.produced.add(stack);
            }
        }
        job.phase = PHASE_STEP;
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
            if (!StockAccess.withdraw(slots, worldNeeds)) {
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
            for (ContainerAccess container : StockAccess.plainContainers(gateway, job.destHandle)) {
                if (remaining.isEmpty()) break;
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

    private JsonObject recipeJson(RecipeDef recipe) {
        JsonObject o = new JsonObject();
        o.addProperty("id", recipe.id);
        o.addProperty("kind", recipe.kind);
        if (recipe.mapId != null) o.addProperty("mapId", recipe.mapId);
        o.addProperty("durationTicks", recipe.durationTicks);
        if (recipe.voltageTier != null) o.addProperty("voltageTier", recipe.voltageTier);
        if (recipe.euPerTick > 0) o.addProperty("euPerTick", recipe.euPerTick);
        if (recipe.amperage > 0) o.addProperty("amperage", recipe.amperage);
        JsonArray inputs = new JsonArray();
        for (Ingredient ingredient : recipe.inputs) {
            JsonObject ing = new JsonObject();
            ing.addProperty("count", ingredient.count);
            if (!ingredient.consumed) ing.addProperty("consumed", false);
            JsonArray options = new JsonArray();
            for (ItemPattern pattern : ingredient.options) {
                JsonObject option = new JsonObject();
                if (pattern.isOre()) {
                    option.addProperty("ore", pattern.ore);
                } else {
                    option.addProperty("item", ItemAliases.abbreviate(pattern.item));
                    option.addProperty("meta", pattern.meta);
                    String displayZh = ItemNameIndex.current()
                        .displayZhFor(pattern.item, pattern.meta, false);
                    if (!displayZh.isEmpty()) option.addProperty("displayZh", displayZh);
                }
                options.add(option);
            }
            ing.add("options", options);
            inputs.add(ing);
        }
        o.add("inputs", inputs);
        if (!recipe.fluidInputs.isEmpty()) {
            JsonArray fluidInputs = new JsonArray();
            for (com.koracan.tea.model.FluidStackData fluid : recipe.fluidInputs) fluidInputs.add(fluid.toJson());
            o.add("fluidInputs", fluidInputs);
        }
        o.add("outputs", recipeOutputsJson(recipe));
        if (!recipe.byproducts.isEmpty()) {
            o.add("byproducts", CraftPlan.stacksToJson(recipe.byproducts));
        }
        if (!recipe.fluidOutputs.isEmpty()) {
            o.add("fluidOutputs", recipeFluidOutputsJson(recipe));
        }
        o.addProperty("favorite", pool.contains(recipe.id));
        return o;
    }

    private static JsonArray recipeOutputsJson(RecipeDef recipe) {
        JsonArray outputs = new JsonArray();
        for (int i = 0; i < recipe.outputs.size(); i++) {
            JsonObject output = recipe.outputs.get(i)
                .toJson(false);
            addChance(output, recipe.outputChance(i));
            outputs.add(output);
        }
        return outputs;
    }

    private static JsonArray recipeFluidOutputsJson(RecipeDef recipe) {
        JsonArray outputs = new JsonArray();
        for (int i = 0; i < recipe.fluidOutputs.size(); i++) {
            FluidStackData fluid = recipe.fluidOutputs.get(i);
            JsonObject output = fluid.toJson();
            addChance(output, recipe.fluidOutputChance(i));
            outputs.add(output);
        }
        return outputs;
    }

    private static void addChance(JsonObject output, int rawChance) {
        if (rawChance >= RecipeDef.FULL_CHANCE) return;
        output.addProperty("chance", rawChance / (double) RecipeDef.FULL_CHANCE);
    }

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
        } catch (TeaException e) {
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

    private static String optionalString(JsonObject params, String name, String fallback) {
        if (params == null || !params.has(name)) return fallback;
        JsonElement el = params.get(name);
        if (el == null || el.isJsonNull()) return fallback;
        if (!el.isJsonPrimitive() || !el.getAsJsonPrimitive()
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

    private static int optionalPositiveInt(JsonObject params, String name, int fallback) {
        if (params == null || !params.has(name)) return fallback;
        JsonElement el = params.get(name);
        if (el == null || el.isJsonNull()) return fallback;
        int value = parseInt(el, name);
        if (value <= 0) throw invalid("Parameter '" + name + "' must be a positive integer");
        return value;
    }

    private static int requireInt(JsonObject params, String name) {
        if (params == null) throw invalid("params object required");
        return parseInt(params.get(name), name);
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
        return ItemAliases.format(stack.item, stack.meta);
    }

    private static String describeStack(ItemStackData stack, int count) {
        return count + "x " + ItemAliases.format(stack.item, stack.meta);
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
                sb.append(item.toString());
            }
        }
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
