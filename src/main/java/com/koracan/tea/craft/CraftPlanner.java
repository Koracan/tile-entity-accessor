package com.koracan.tea.craft;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import com.koracan.tea.model.ItemStackData;
import com.koracan.tea.model.OreDictionaryLookup;

/**
 * Pure recursive crafting planner. Consumes a working copy of the given stock snapshot and returns ordered steps
 * (dependencies first) or aggregated missing leaf items. Recipes are taken only from the supplied catalog (the
 * curated favorite pool) in its order; the first recipe that fully plans wins. Cycles are rejected through an active
 * item stack and work is bounded by step, depth and attempt budgets.
 */
public final class CraftPlanner {

    public static final int DEFAULT_MAX_STEPS = 500;
    public static final int DEFAULT_MAX_DEPTH = 32;
    public static final int DEFAULT_ATTEMPT_BUDGET = 20000;
    public static final int PER_CANDIDATE_BUDGET = 300;

    private final int maxSteps;
    private final int maxDepth;

    public CraftPlanner() {
        this(DEFAULT_MAX_STEPS, DEFAULT_MAX_DEPTH);
    }

    public CraftPlanner(int maxSteps, int maxDepth) {
        if (maxSteps <= 0) throw new IllegalArgumentException("maxSteps must be positive");
        if (maxDepth <= 0) throw new IllegalArgumentException("maxDepth must be positive");
        this.maxSteps = maxSteps;
        this.maxDepth = maxDepth;
    }

    public int maxSteps() {
        return maxSteps;
    }

    public int maxDepth() {
        return maxDepth;
    }

    public CraftPlan plan(ItemStackData target, int count, StockSnapshot stock, RecipeCatalog catalog) {
        if (target == null) throw new IllegalArgumentException("target must not be null");
        if (count <= 0) throw new IllegalArgumentException("count must be positive");
        if (catalog == null) throw new IllegalArgumentException("catalog must not be null");

        ItemStackData normalizedTarget = target.withCount(count);
        StateRef ref = new StateRef(new PlanState(stock == null ? new StockSnapshot() : stock.copy()));
        PlanContext ctx = new PlanContext(catalog);
        List<ItemStackData> satisfied = new ArrayList<ItemStackData>();
        List<MissingItem> missing = new ArrayList<MissingItem>();
        ItemPattern rootPattern = new ItemPattern(target.item, target.meta);

        boolean ok = satisfy(rootPattern, count, 0, ref, ctx, true, satisfied, missing);
        if (ok) {
            return new CraftPlan(
                true,
                ref.s.steps,
                Collections.<MissingItem>emptyList(),
                normalizedTarget,
                count,
                Collections.<ItemStackData>emptyList());
        }
        List<MissingItem> merged = mergeMissing(missing);
        if (merged.isEmpty()) merged = singleMissing(rootPattern, count);
        return new CraftPlan(
            false,
            Collections.<CraftStep>emptyList(),
            merged,
            normalizedTarget,
            count,
            Collections.<ItemStackData>emptyList());
    }

    private boolean satisfy(ItemPattern pattern, int amount, int depth, StateRef ref, PlanContext ctx, boolean root,
        List<ItemStackData> satisfied, List<MissingItem> missingOut) {
        int need = amount;

        // Non-root requirements use existing stock first; the root requirement is incremental and always crafts the
        // full requested count without consuming existing stock of the target item.
        if (!root) {
            List<ItemStackData> fromStock = ref.s.stock.takeDetailed(pattern, need);
            int taken = sum(fromStock);
            if (taken > 0) {
                satisfied.addAll(fromStock);
                need -= taken;
            }
        }
        if (need <= 0) return true;

        if (depth >= maxDepth) {
            missingOut.addAll(singleMissing(pattern, need));
            return false;
        }
        if (ref.s.steps.size() >= maxSteps) {
            missingOut.addAll(singleMissing(pattern, need));
            return false;
        }

        if (pattern.isOre()) {
            return satisfyOre(pattern, need, depth, ref, ctx, satisfied, missingOut);
        }

        List<RecipeDef> candidates = ctx.recipesFor(pattern);
        if (candidates.isEmpty()) {
            missingOut.addAll(singleMissing(pattern, need));
            return false;
        }

        List<MissingItem> bestMissing = null;
        for (RecipeDef recipe : candidates) {
            if (recipe == null || recipe.outputs.isEmpty()) continue;
            if (ctx.budget.remaining <= 0) {
                bestMissing = pickBetter(bestMissing, singleMissing(pattern, need));
                break;
            }
            int globalBefore = ctx.budget.remaining;
            int cap = Math.min(globalBefore, PER_CANDIDATE_BUDGET);
            ctx.budget.remaining = cap;
            CandidateResult result = tryRecipe(recipe, pattern, need, depth, ref, ctx, satisfied);
            int used = cap - ctx.budget.remaining;
            ctx.budget.remaining = globalBefore - used;
            if (result.ok) return true;
            if (result.missing != null) bestMissing = pickBetter(bestMissing, result.missing);
        }

        if (bestMissing == null) bestMissing = singleMissing(pattern, need);
        missingOut.addAll(bestMissing);
        return false;
    }

    private boolean satisfyOre(ItemPattern orePattern, int need, int depth, StateRef ref, PlanContext ctx,
        List<ItemStackData> satisfied, List<MissingItem> missingOut) {
        List<ItemStackData> members = OreDictionaryLookup.current()
            .ores(orePattern.ore);
        if (members != null) {
            Set<String> seen = new LinkedHashSet<String>();
            for (ItemStackData member : members) {
                if (member == null || member.item == null || member.item.isEmpty()) continue;
                ItemPattern memberPattern = new ItemPattern(member.item, member.meta);
                if (!seen.add(memberPattern.key())) continue;
                if (!ctx.budget.tryConsume()) break;
                PlanState trial = ref.s.copy();
                StateRef trialRef = new StateRef(trial);
                List<ItemStackData> memberTaken = new ArrayList<ItemStackData>();
                List<MissingItem> memberMissing = new ArrayList<MissingItem>();
                if (satisfy(memberPattern, need, depth, trialRef, ctx, false, memberTaken, memberMissing)) {
                    satisfied.addAll(memberTaken);
                    ref.s = trialRef.s;
                    return true;
                }
            }
        }
        missingOut.addAll(singleMissing(orePattern, need));
        return false;
    }

    private CandidateResult tryRecipe(RecipeDef recipe, ItemPattern pattern, int need, int depth, StateRef ref,
        PlanContext ctx, List<ItemStackData> satisfied) {
        long perCraftLong = 0;
        ItemStackData sampleMatch = null;
        for (ItemStackData out : recipe.outputs) {
            if (out == null) continue;
            if (pattern.matches(out)) {
                perCraftLong += out.count;
                if (sampleMatch == null) sampleMatch = out;
            }
        }
        if (perCraftLong <= 0 || perCraftLong > Integer.MAX_VALUE) return CandidateResult.fail(null);
        int perCraft = (int) perCraftLong;
        long craftsLong = ((long) need + perCraft - 1) / perCraft;
        if (craftsLong <= 0 || craftsLong > Integer.MAX_VALUE) {
            return CandidateResult.fail(singleMissing(pattern, need));
        }
        int crafts = (int) craftsLong;

        List<ItemStackData> stepProduces = scaleOutputs(recipe.outputs, crafts);
        List<ItemStackData> stepByproducts = scaleOutputs(recipe.byproducts, crafts);
        if (stepProduces == null || stepByproducts == null) {
            return CandidateResult.fail(singleMissing(pattern, need));
        }
        List<ItemStackData> stepAllProduces = new ArrayList<ItemStackData>(stepProduces.size() + stepByproducts.size());
        stepAllProduces.addAll(stepProduces);
        stepAllProduces.addAll(stepByproducts);
        stepAllProduces = aggregateStacks(stepAllProduces);

        String activeKey = activeKey(pattern, sampleMatch);
        if (ref.s.active.contains(activeKey)) return CandidateResult.fail(singleMissing(pattern, need));
        if (ref.s.steps.size() >= maxSteps) return CandidateResult.fail(singleMissing(pattern, need));

        PlanState trial = ref.s.copy();
        trial.active.add(activeKey);
        StateRef trialRef = new StateRef(trial);
        boolean inputsOk = true;
        List<ItemStackData> stepConsumes = new ArrayList<ItemStackData>();
        List<MissingItem> inputMissing = new ArrayList<MissingItem>();

        for (Ingredient ingredient : recipe.inputs) {
            long totalLong = (long) ingredient.count * crafts;
            if (totalLong <= 0 || totalLong > Integer.MAX_VALUE) {
                inputsOk = false;
                inputMissing.addAll(singleMissing(ingredient.options.get(0), need));
                continue;
            }
            if (inputsOk) {
                IngredientResult ir = satisfyIngredient(ingredient, (int) totalLong, depth + 1, trialRef, ctx);
                if (!ir.ok) {
                    inputsOk = false;
                    inputMissing.addAll(ir.missing);
                } else {
                    stepConsumes.addAll(ir.consumed);
                }
            } else {
                // The recipe already failed; do not search remaining inputs, just note them as missing so the caller
                // gets a useful summary without exponential backtracking.
                inputMissing.addAll(singleMissing(ingredient.options.get(0), (int) totalLong));
            }
        }
        if (!inputsOk) {
            List<MissingItem> m = inputMissing.isEmpty() ? singleMissing(pattern, need) : mergeMissing(inputMissing);
            return CandidateResult.fail(m);
        }

        // Credit all outputs (including byproducts) to the trial stock, then consume what this need requires.
        for (ItemStackData produced : stepAllProduces) trialRef.s.stock.add(produced);
        List<ItemStackData> finalTaken = trialRef.s.stock.takeDetailed(pattern, need);
        if (sum(finalTaken) < need) return CandidateResult.fail(singleMissing(pattern, need));
        if (trialRef.s.steps.size() + 1 > maxSteps) return CandidateResult.fail(singleMissing(pattern, need));

        trialRef.s.steps.add(new CraftStep(recipe, crafts, aggregateStacks(stepConsumes), stepAllProduces));
        trialRef.s.active.remove(activeKey);

        satisfied.addAll(finalTaken);
        ref.s = trialRef.s;
        return CandidateResult.success();
    }

    private static final class CandidateResult {

        final boolean ok;
        final List<MissingItem> missing;

        private CandidateResult(boolean ok, List<MissingItem> missing) {
            this.ok = ok;
            this.missing = missing;
        }

        static CandidateResult success() {
            return new CandidateResult(true, null);
        }

        static CandidateResult fail(List<MissingItem> missing) {
            return new CandidateResult(false, missing);
        }
    }

    private IngredientResult satisfyIngredient(Ingredient ingredient, int amount, int depth, StateRef ref,
        PlanContext ctx) {
        int need = amount;
        List<ItemStackData> consumed = new ArrayList<ItemStackData>();

        // Consume existing stock across all options in option order first.
        for (ItemPattern option : ingredient.options) {
            if (need <= 0) break;
            List<ItemStackData> taken = ref.s.stock.takeDetailed(option, need);
            consumed.addAll(taken);
            need -= sum(taken);
        }
        if (need <= 0) return IngredientResult.success(consumed);

        List<MissingItem> bestMissing = null;
        int bestScore = Integer.MAX_VALUE;
        for (ItemPattern option : ingredient.options) {
            if (!ctx.budget.tryConsume()) {
                bestMissing = pickBetter(bestMissing, singleMissing(option, need));
                break;
            }
            PlanState trial = ref.s.copy();
            StateRef trialRef = new StateRef(trial);
            List<ItemStackData> optionTaken = new ArrayList<ItemStackData>();
            List<MissingItem> optionMissing = new ArrayList<MissingItem>();
            if (satisfy(option, need, depth, trialRef, ctx, false, optionTaken, optionMissing)) {
                consumed.addAll(optionTaken);
                ref.s = trialRef.s;
                return IngredientResult.success(consumed);
            }
            if (!optionMissing.isEmpty()) {
                List<MissingItem> merged = mergeMissing(optionMissing);
                if (missingScore(merged) < bestScore) {
                    bestScore = missingScore(merged);
                    bestMissing = merged;
                }
            }
        }
        if (bestMissing == null) bestMissing = singleMissing(ingredient.options.get(0), need);
        return IngredientResult.fail(bestMissing);
    }

    private static String activeKey(ItemPattern pattern, ItemStackData match) {
        if (pattern.isOre()) return "ore:" + pattern.ore;
        if (pattern.meta != ItemPattern.WILDCARD_META) return pattern.item + "@" + pattern.meta;
        if (match != null) return match.item + "@" + match.meta;
        return pattern.item + "@*";
    }

    private static List<ItemStackData> scaleOutputs(List<ItemStackData> outputs, int crafts) {
        List<ItemStackData> scaled = new ArrayList<ItemStackData>();
        for (ItemStackData out : outputs) {
            if (out == null || out.count <= 0) continue;
            long total = (long) out.count * crafts;
            if (total <= 0 || total > Integer.MAX_VALUE) return null;
            scaled.add(out.withCount((int) total));
        }
        return aggregateStacks(scaled);
    }

    static List<ItemStackData> aggregateStacks(List<ItemStackData> stacks) {
        LinkedHashMap<String, ItemStackData> merged = new LinkedHashMap<String, ItemStackData>();
        for (ItemStackData s : stacks) {
            if (s == null || s.count <= 0) continue;
            String key = StockSnapshot.keyOf(s);
            ItemStackData existing = merged.get(key);
            if (existing == null) {
                merged.put(key, s);
            } else {
                long total = (long) existing.count + s.count;
                int count = total > Integer.MAX_VALUE ? Integer.MAX_VALUE : (int) total;
                merged.put(key, existing.withCount(count));
            }
        }
        return new ArrayList<ItemStackData>(merged.values());
    }

    private static List<MissingItem> singleMissing(ItemPattern pattern, int count) {
        if (pattern.isOre()) return Collections.singletonList(MissingItem.ore(pattern.ore, count));
        ItemStackData proto = new ItemStackData(
            pattern.item,
            pattern.meta == ItemPattern.WILDCARD_META ? 0 : pattern.meta,
            count,
            "",
            null,
            "");
        return Collections.singletonList(new MissingItem(proto, count));
    }

    private static List<MissingItem> singleMissing(ItemStackData proto, int count) {
        return Collections.singletonList(new MissingItem(proto, count));
    }

    static List<MissingItem> mergeMissing(List<MissingItem> items) {
        LinkedHashMap<String, MissingItem> merged = new LinkedHashMap<String, MissingItem>();
        if (items != null) {
            for (MissingItem m : items) {
                if (m == null || m.count <= 0) continue;
                String key = m.ore != null ? "ore\u0000" + m.ore : StockSnapshot.keyOf(m.item);
                MissingItem existing = merged.get(key);
                if (existing == null) {
                    merged.put(key, m);
                } else {
                    long total = (long) existing.count + m.count;
                    int count = total > Integer.MAX_VALUE ? Integer.MAX_VALUE : (int) total;
                    merged.put(
                        key,
                        existing.ore != null ? MissingItem.ore(existing.ore, count)
                            : new MissingItem(existing.item, count));
                }
            }
        }
        return new ArrayList<MissingItem>(merged.values());
    }

    private static int missingScore(List<MissingItem> items) {
        long total = 0;
        for (MissingItem m : items) total += m.count;
        long score = total * 1000L + items.size();
        return score > Integer.MAX_VALUE ? Integer.MAX_VALUE : (int) score;
    }

    private static List<MissingItem> pickBetter(List<MissingItem> current, List<MissingItem> candidate) {
        if (current == null) return candidate;
        if (candidate == null) return current;
        return missingScore(candidate) < missingScore(current) ? candidate : current;
    }

    private static int sum(List<ItemStackData> stacks) {
        return StockSnapshot.sum(stacks);
    }

    private static final class PlanState {

        StockSnapshot stock;
        final List<CraftStep> steps = new ArrayList<CraftStep>();
        final Set<String> active = new LinkedHashSet<String>();

        PlanState(StockSnapshot stock) {
            this.stock = stock;
        }

        PlanState copy() {
            PlanState c = new PlanState(stock.copy());
            c.steps.addAll(steps);
            c.active.addAll(active);
            return c;
        }
    }

    private static final class StateRef {

        PlanState s;

        StateRef(PlanState s) {
            this.s = s;
        }
    }

    private static final class PlanContext {

        final RecipeCatalog catalog;
        final Map<String, List<RecipeDef>> recipeCache = new HashMap<String, List<RecipeDef>>();
        final AttemptBudget budget = new AttemptBudget(DEFAULT_ATTEMPT_BUDGET);

        PlanContext(RecipeCatalog catalog) {
            this.catalog = catalog;
        }

        /** Memoized catalog lookup per pattern within one plan call. */
        List<RecipeDef> recipesFor(ItemPattern pattern) {
            if (pattern.isOre()) return Collections.emptyList();
            String key = pattern.key();
            List<RecipeDef> cached = recipeCache.get(key);
            if (cached != null) return cached;
            ItemStackData proto = new ItemStackData(pattern.item, pattern.meta, 1, "", null, "");
            List<RecipeDef> found = catalog.recipesFor(proto);
            List<RecipeDef> copy = found == null ? Collections.<RecipeDef>emptyList()
                : Collections.unmodifiableList(new ArrayList<RecipeDef>(found));
            recipeCache.put(key, copy);
            return copy;
        }
    }

    /** Shared backtracking budget across all trial branches of one plan call. */
    private static final class AttemptBudget {

        int remaining;

        AttemptBudget(int remaining) {
            this.remaining = remaining;
        }

        boolean tryConsume() {
            if (remaining <= 0) return false;
            remaining--;
            return true;
        }
    }

    private static final class IngredientResult {

        final boolean ok;
        final List<ItemStackData> consumed;
        final List<MissingItem> missing;

        private IngredientResult(boolean ok, List<ItemStackData> consumed, List<MissingItem> missing) {
            this.ok = ok;
            this.consumed = consumed;
            this.missing = missing;
        }

        static IngredientResult success(List<ItemStackData> consumed) {
            return new IngredientResult(true, consumed, Collections.<MissingItem>emptyList());
        }

        static IngredientResult fail(List<MissingItem> missing) {
            return new IngredientResult(false, Collections.<ItemStackData>emptyList(), missing);
        }
    }
}
