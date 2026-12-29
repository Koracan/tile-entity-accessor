# 05: Recursive crafting planner, job engine, vanilla + GT recipe catalog, craft API

**What to build:** packages `com.koracan.tea.craft`, `com.koracan.tea.craft.vanilla`, `com.koracan.tea.craft.gt`
implementing recursive crafting as specified in `docs/spec/v1.md` section Crafting semantics. Read the spec fully
(Protocol craft.*/job.*, World gateway semantics, Environment). This is the largest ticket; keep pure logic separate
from MC/GT access so most of it is unit testable with fakes.

- Craft model (in `craft` package, plain classes): `ItemPattern {String item; int meta (-1 wildcard); boolean
  matches(ItemStackData)}`; `Ingredient {List<ItemPattern> options; int count}`; `RecipeDef {String id; String kind
  ("vanilla" or "machine"); String mapId (nullable for vanilla); List<Ingredient> inputs; List<ItemStackData>
  outputs (prototypes, count per craft); int durationTicks; }`; `CraftStep {RecipeDef recipe; int crafts; List<...>
  consumes; produces;}`; `CraftPlan {boolean feasible; List<CraftStep> steps; List<MissingItem> missing;
  ItemStackData target; int count}`; `StockSnapshot` (multiset of ItemStackData by item identity ignoring count, plus
  counts; helper `take(pattern, count)` simulates consumption).
- `RecipeCatalog` interface in `craft`: `List<RecipeDef> recipesFor(ItemStackData target)` (recipes producing an item
  matching target.sameItem, including fuzzy meta wildcard prototypes?) and `List<String> knownRecipeMaps()` if handy;
  plus `ItemStackData resolveItem(String query, Collection<ItemStackData> knownItems)` helper that uses
  ItemQuery.matches against possible outputs/known item types, returning AMBIGUOUS (-32005, data list) on multiple
  distinct item identities, NOT_FOUND (-32004) when none.
- `CraftPlanner` (pure): `plan(ItemStackData target, int count, StockSnapshot stock, RecipeCatalog catalog)`.
  DFS bottom-up with memoization: already-available stock counts toward needs; expand missing amounts through recipes
  (try each recipe in order; first that fully plans wins); `Ingredient` satisfaction: consume from stock first, then
  match options against planned byproducts, then recursively craft using an option's item as sub-target; craft
  amounts rounded up by output stack size; byproducts added to stock; cycle protection via active target stack set
  (a target currently being expanded is not expanded again through the same item); budgets: max 500 steps, depth 32;
  when infeasible aggregate missing leaf items (`missing:[{item:StackView, count}]`). Deterministic ordering of
  steps (dependencies before consumers) and inputs.
- Vanilla recipe source (`craft.vanilla.VanillaRecipeSource implements RecipeCatalog` built once after init): scan
  `CraftingManager.getInstance().getRecipeList()`; for each `IRecipe` take output and inputs: shaped recipes (incl.
  Forge `ShapedOreRecipe`) and shapeless (incl. `ShapelessOreRecipe`); expand ore dictionary alternatives via
  `OreDictionary.getOres` into ItemPattern options (dedupe); wildcard meta 32767 -> meta -1; ignore recipes whose
  output is null or has stackSize <= 0; recipe id deterministic (e.g. "vanilla:<index>"); `kind=vanilla`; count
  semantics: shaped/shapeless consume 1 of each ingredient slot occurrence (list may contain duplicates). `known`
  item prototypes for resolveItem. Cache recipesFor by item key. Note: Forge 1.7.10 ore recipe classes may need
  reflection or accessor (check available methods/fields on `ShapedOreRecipe`/`ShapelessOreRecipe` in the 1.7.10 dev
  jar; fields may be private). If an ore recipe cannot be introspected cleanly, skip it rather than crash.
- GT recipe source (`craft.gt.GtRecipeSource implements RecipeCatalog`): for recipe maps of loaded machines
  (`ContainerAccess.recipeMapIds()`), find the GT `RecipeMap` instance by id (build a registry by scanning
  `gregtech.api.recipe.RecipeMaps` public static fields with reflection once, or by map unlocalized name). Iterate its
  recipes lazily on first use per map (`RecipeMap` API in GT5u 5.09.54: inspect e.g. `getRecipes()`/backend; skip
  hidden/fake recipes if flags exist); convert item inputs (GT `GTRecipe.mInputs`, filter null; meta 32767 -> -1
  wildcard; ore dict handled already by GT recipe items) to Ingredients, outputs (`mOutputs`, ignore null) to
  ItemStackData; skip recipes with any non-empty fluid inputs (`mFluidInputs`/`mFluidOutputs`; ignore fluid outputs);
  `mapId` = the machine's recipeMapIds entry; `durationTicks = mDuration`; recipe id "gt:<mapId>:<index>". Cache
  recipesFor by item key. Conversion helpers ItemStack->ItemStackData may duplicate a small codec (do NOT depend on
  the `mc` package from ticket 02; keep your own inside `craft` or wait for integration).
- `CraftJobEngine implements ApiModule` (needs `WorldGateway`, `EventSink`, `RecipeCatalog`/`RecipeCatalogFactory`, and
  tick task via `onTick()`; lead wires `tickQueue.addTickTask(engine::onTick)`):
  - API methods: `craft.plan`, `craft.order`, `job.status`, `job.list`, `job.cancel`. Strict param validation
    (-32602). Job ids "j1", "j2", ... states queued|running|done|failed|cancelled. Publish `job.state` events via
    EventSink on transitions (data {jobId, state, item, count, error?}).
  - Build StockSnapshot from gateway.listLoaded(): open each container; eligible withdrawal slots in priority order:
    plain containers (chest/container) -> machine output slots -> idle machine input slots (skip running machines);
    never touch running machine slots. Track which slot each item came from for withdrawal/delivery.
  - Execution per plan step, on tick thread, non-blocking per tick:
    - vanilla step: withdraw inputs from eligible slots (all-or-nothing per withdrawal; if stock changed and
      unavailable -> fail with clear error), add outputs to an internal job buffer map (ItemStackData->count).
    - machine step: find an idle (machine().running == false, formed) machine whose recipeMapIds contains step mapId;
      if none -> fail. Insert inputs into its input-role slots (respect canInsert/capacity/stacking; retry next tick
      up to a timeout e.g. 200 ticks if no machine has space yet; return to this step) - use all-or-nothing: if
      inputs cannot fully fit, do not partially insert. Wait until machine starts running (poll state each tick;
      start timeout ~200 ticks) then until it stops (run timeout max(200, durationTicks*4+400)); after completion
      extract the recipe's outputs from its output-role slots into the job buffer (take only amounts expected; also
      pick up extra copies if the machine produced them? keep simple: take recipe outputs up to expected total). If
      machine never starts or output missing at timeout -> fail job with machine state/error in message.
    - Job buffer: final delivery when plan completes: insert target items into destination (`to` handle + optional
      slot; default any insertable slot on that handle) first, then leftovers/byproducts: try destination, then other
      plain containers, finally spawn `EntityItem` at destination container position (use World from server; only
      for this final fallback). Record result `{delivered:[...], produced:[...], leftoverDropped:[...]}`.
    - Cancellation (`job.cancel`): if queued -> cancelled immediately; if running -> flag; engine stops at next tick
      boundary (machine already loaded keeps running; items in buffer delivered best-effort as above); publish state.
    - Job queue: only one active job; others queued and started in order.
  - Also provide `onTick()` that advances at most one step/state transition per tick (bounded work) and handles
    timeouts.
  - Output JSON shapes per spec. `craft.plan` does not mutate and uses the current stock snapshot; infeasible plan
    still returns `feasible:false` with missing list (NOT an error).
- Unit tests: planner (chain log->planks->sticks, round-up counts, alternatives choosing, cycle rejection, missing
  aggregation, byproducts credited, budget limits); resolveItem ambiguity/not found; EventLog-level job state events
  with a fake EventSink; job engine with a `FakeWorldGateway` containing fake containers and a fake machine that
  transitions idle->running->idle over ticks: vanilla chain execution end-to-end through ticks, machine recipe
  execution via fake machine, failure/timeout paths, destination fallback order, cancellation, single-job queue.
  Do not start Minecraft; if vanilla recipe classes cannot be unit tested without MC bootstrap, keep
  `VanillaRecipeSource` construction logic thin and test the planner with hand-built RecipeDefs.

**Blocked by:** None (interfaces are in the base repo; lead wires WorldGateway from ticket 02 at integration).

**Status:** ready-for-agent

- [ ] `scripts/gradle test --tests 'com.koracan.tea.craft.*'` passes
- [ ] `scripts/gradle build` succeeds after `spotlessApply`
- [ ] Only new files under `com.koracan.tea.craft.*` and tests; no edits to `model/`, `TeaMod`, or other packages
- [ ] Report clearly what GT recipe features are supported/skipped (fluid inputs, hidden recipes, single-block map lookup)
