package com.koracan.tea.craft;

import static com.koracan.tea.craft.Fakes.stack;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import org.junit.Test;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.koracan.tea.model.ItemLookup;
import com.koracan.tea.model.ItemStackData;

public class CraftPlannerTest {

    private static final String LOG = "minecraft:log";
    private static final String PLANKS = "minecraft:planks";
    private static final String STICKS = "minecraft:stick";

    private static ItemPattern pat(String item, int meta) {
        return new ItemPattern(item, meta);
    }

    private static Ingredient ing(ItemPattern pattern, int count) {
        return new Ingredient(pattern, count);
    }

    private static RecipeDef recipe(String id, List<Ingredient> inputs, ItemStackData... outputs) {
        return new RecipeDef(id, RecipeDef.KIND_VANILLA, null, inputs, Arrays.asList(outputs), 0);
    }

    private static RecipeDef machineRecipe(String id, String mapId, int duration, List<Ingredient> inputs,
        ItemStackData... outputs) {
        return new RecipeDef(id, RecipeDef.KIND_MACHINE, mapId, inputs, Arrays.asList(outputs), duration);
    }

    private static TestCatalogBuilder vanillaChain() {
        return new TestCatalogBuilder().add(
            recipe("vanilla:planks", Collections.singletonList(ing(pat(LOG, 0), 1)), stack(PLANKS, 0, 4)),
            recipe("vanilla:sticks", Collections.singletonList(ing(pat(PLANKS, 0), 2)), stack(STICKS, 0, 4)));
    }

    private static final class TestCatalogBuilder {

        final Fakes.TestCatalog catalog = new Fakes.TestCatalog(ItemLookup.empty());

        TestCatalogBuilder add(RecipeDef... defs) {
            catalog.add(defs);
            return this;
        }
    }

    @Test
    public void chainLogToPlanksToSticksOrdersDependenciesFirst() {
        CraftPlanner planner = new CraftPlanner(ItemLookup.empty());
        CraftPlan plan = planner
            .plan(stack(STICKS, 0, 1), 4, StockSnapshot.of(stack(LOG, 0, 1)), vanillaChain().catalog);

        assertTrue(plan.feasible);
        assertEquals(2, plan.steps.size());
        assertTrue(plan.missing.isEmpty());
        assertEquals(4, plan.count);

        CraftStep plankStep = plan.steps.get(0);
        assertEquals("vanilla:planks", plankStep.recipe.id);
        assertEquals(1, plankStep.crafts);
        assertEquals(1, plankStep.consumes.size());
        assertEquals(LOG, plankStep.consumes.get(0).item.registryName());
        assertEquals(1, plankStep.consumes.get(0).count);
        assertEquals(1, plankStep.produces.size());
        assertEquals(PLANKS, plankStep.produces.get(0).item.registryName());
        assertEquals(4, plankStep.produces.get(0).count);

        CraftStep stickStep = plan.steps.get(1);
        assertEquals("vanilla:sticks", stickStep.recipe.id);
        assertEquals(1, stickStep.crafts);
        assertEquals(1, stickStep.consumes.size());
        assertEquals(PLANKS, stickStep.consumes.get(0).item.registryName());
        assertEquals(2, stickStep.consumes.get(0).count);
        assertEquals(4, stickStep.produces.get(0).count);
    }

    @Test
    public void roundsCraftCountsUpByOutputStackSize() {
        CraftPlanner planner = new CraftPlanner(ItemLookup.empty());
        CraftPlan sticksPlan = planner
            .plan(stack(STICKS, 0, 1), 5, StockSnapshot.of(stack(LOG, 0, 1)), vanillaChain().catalog);
        assertTrue(sticksPlan.feasible);
        assertEquals(2, sticksPlan.steps.size());
        assertEquals(1, sticksPlan.steps.get(0).crafts);
        assertEquals(2, sticksPlan.steps.get(1).crafts);
        assertEquals(4, sticksPlan.steps.get(1).consumes.get(0).count);
        assertEquals(8, sticksPlan.steps.get(1).produces.get(0).count);

        CraftPlan planksPlan = planner
            .plan(stack(PLANKS, 0, 1), 5, StockSnapshot.of(stack(LOG, 0, 2)), vanillaChain().catalog);
        assertTrue(planksPlan.feasible);
        assertEquals(1, planksPlan.steps.size());
        assertEquals(2, planksPlan.steps.get(0).crafts);
        assertEquals(2, planksPlan.steps.get(0).consumes.get(0).count);
        assertEquals(8, planksPlan.steps.get(0).produces.get(0).count);
    }

    @Test
    public void containerByproductsAreProducedCreditedButNotTargetable() {
        ItemStackData tank = stack("test:tank", 0, 1);
        ItemStackData bucket = stack("minecraft:bucket", 0, 1);
        ItemStackData waterBucket = stack("minecraft:water_bucket", 0, 1);
        RecipeDef tankRecipe = new RecipeDef(
            "vanilla:tank",
            RecipeDef.KIND_VANILLA,
            null,
            Collections.singletonList(ing(pat("minecraft:water_bucket", 0), 1)),
            Collections.singletonList(tank),
            Collections.singletonList(bucket),
            0);
        Fakes.TestCatalog catalog = new Fakes.TestCatalog(ItemLookup.empty()).add(tankRecipe);
        CraftPlanner planner = new CraftPlanner(ItemLookup.empty());

        CraftPlan plan = planner.plan(tank, 1, StockSnapshot.of(waterBucket), catalog);
        assertTrue(plan.feasible);
        assertEquals(1, plan.steps.size());
        assertEquals(2, plan.steps.get(0).produces.size());
        boolean sawBucket = false;
        for (ItemStackData produced : plan.steps.get(0).produces) {
            if ("minecraft:bucket".equals(produced.item.registryName())) sawBucket = true;
        }
        assertTrue(sawBucket);

        CraftPlan bucketPlan = planner.plan(bucket, 1, new StockSnapshot(), catalog);
        assertFalse(bucketPlan.feasible);
    }

    @Test
    public void rootIsIncrementalWhileIngredientsUseExistingStock() {
        CraftPlanner planner = new CraftPlanner(ItemLookup.empty());
        StockSnapshot stock = StockSnapshot.of(stack(STICKS, 0, 6), stack(PLANKS, 0, 2));
        CraftPlan plan = planner.plan(stack(STICKS, 0, 1), 4, stock, vanillaChain().catalog);

        assertTrue(plan.feasible);
        assertEquals(1, plan.steps.size());
        assertEquals("vanilla:sticks", plan.steps.get(0).recipe.id);
        assertEquals(1, plan.steps.get(0).crafts);
        assertEquals(PLANKS, plan.steps.get(0).consumes.get(0).item.registryName());
        assertEquals(2, plan.steps.get(0).consumes.get(0).count);
        assertEquals(4, plan.steps.get(0).produces.get(0).count);
    }

    @Test
    public void ingredientAlternativesUseStockFirstInOptionOrderThenCraft() {
        ItemPattern oak = pat(PLANKS, 0);
        ItemPattern birch = pat(PLANKS, 1);
        Ingredient anyPlanks = new Ingredient(Arrays.asList(oak, birch), 2);
        Fakes.TestCatalog catalog = new Fakes.TestCatalog(ItemLookup.empty()).add(
            recipe("vanilla:sticks", Collections.singletonList(anyPlanks), stack(STICKS, 0, 4)),
            recipe("vanilla:oak_planks", Collections.singletonList(ing(pat(LOG, 0), 1)), stack(PLANKS, 0, 4)),
            recipe("vanilla:birch_planks", Collections.singletonList(ing(pat(LOG, 1), 1)), stack(PLANKS, 1, 4)));
        CraftPlanner planner = new CraftPlanner(ItemLookup.empty());

        // Birch stock satisfies the whole ingredient; no planks step is planned.
        CraftPlan birchPlan = planner.plan(stack(STICKS, 0, 1), 4, StockSnapshot.of(stack(PLANKS, 1, 2)), catalog);
        assertTrue(birchPlan.feasible);
        assertEquals(1, birchPlan.steps.size());
        assertEquals(1, birchPlan.steps.get(0).consumes.size());
        assertEquals(1, birchPlan.steps.get(0).consumes.get(0).meta);
        assertEquals(2, birchPlan.steps.get(0).consumes.get(0).count);

        // Mixed stock is consumed in option order.
        CraftPlan mixed = planner
            .plan(stack(STICKS, 0, 1), 4, StockSnapshot.of(stack(PLANKS, 1, 1), stack(PLANKS, 0, 1)), catalog);
        assertTrue(mixed.feasible);
        assertEquals(2, mixed.steps.get(0).consumes.size());
        assertEquals(0, mixed.steps.get(0).consumes.get(0).meta);
        assertEquals(1, mixed.steps.get(0).consumes.get(1).meta);

        // No planks in stock: oak option (first) cannot be made (no oak log), birch option succeeds.
        CraftPlan crafted = planner.plan(stack(STICKS, 0, 1), 4, StockSnapshot.of(stack(LOG, 1, 1)), catalog);
        assertTrue(crafted.feasible);
        assertEquals(2, crafted.steps.size());
        assertEquals("vanilla:birch_planks", crafted.steps.get(0).recipe.id);
        assertEquals(1, crafted.steps.get(0).produces.get(0).meta);
        assertEquals("vanilla:sticks", crafted.steps.get(1).recipe.id);
    }

    @Test
    public void partialStockPlusCraftAggregatesConcreteConsumes() {
        ItemPattern oak = pat(PLANKS, 0);
        ItemPattern birch = pat(PLANKS, 1);
        Ingredient anyPlanks = new Ingredient(Arrays.asList(oak, birch), 2);
        Fakes.TestCatalog catalog = new Fakes.TestCatalog(ItemLookup.empty()).add(
            recipe("vanilla:sticks", Collections.singletonList(anyPlanks), stack(STICKS, 0, 4)),
            recipe("vanilla:oak_planks", Collections.singletonList(ing(pat(LOG, 0), 1)), stack(PLANKS, 0, 4)));
        CraftPlan plan = new CraftPlanner(ItemLookup.empty())
            .plan(stack(STICKS, 0, 1), 4, StockSnapshot.of(stack(PLANKS, 1, 1), stack(LOG, 0, 1)), catalog);

        assertTrue(plan.feasible);
        assertEquals(2, plan.steps.size());
        CraftStep stickStep = plan.steps.get(1);
        assertEquals(2, stickStep.consumes.size());
        assertEquals(1, stickStep.consumes.get(0).meta); // birch from stock first (option order)
        assertEquals(1, stickStep.consumes.get(0).count);
        assertEquals(0, stickStep.consumes.get(1).meta);
        assertEquals(1, stickStep.consumes.get(1).count);
    }

    @Test
    public void cyclesAreRejected() {
        Fakes.TestCatalog catalog = new Fakes.TestCatalog(ItemLookup.empty()).add(
            recipe("a", Collections.singletonList(ing(pat("item:a", 0), 1)), stack("item:b", 0, 1)),
            recipe("b", Collections.singletonList(ing(pat("item:b", 0), 1)), stack("item:a", 0, 1)));
        CraftPlan plan = new CraftPlanner(ItemLookup.empty())
            .plan(stack("item:a", 0, 1), 1, new StockSnapshot(), catalog);
        assertFalse(plan.feasible);
        assertTrue(plan.steps.isEmpty());
        assertFalse(plan.missing.isEmpty());
        assertEquals("item:a", plan.missing.get(0).item.item.registryName());
        assertEquals(1, plan.missing.get(0).count);

        Fakes.TestCatalog selfCycle = new Fakes.TestCatalog(ItemLookup.empty())
            .add(recipe("self", Collections.singletonList(ing(pat("item:a", 0), 1)), stack("item:a", 0, 1)));
        CraftPlan selfPlan = new CraftPlanner(ItemLookup.empty())
            .plan(stack("item:a", 0, 1), 1, new StockSnapshot(), selfCycle);
        assertFalse(selfPlan.feasible);
    }

    @Test
    public void missingItemsAreAggregatedAcrossInputs() {
        Fakes.TestCatalog catalog = new Fakes.TestCatalog(ItemLookup.empty()).add(
            recipe(
                "t",
                Arrays.asList(ing(pat("item:a", 0), 2), ing(pat("item:b", 0), 3), ing(pat("item:c", 0), 1)),
                stack("item:t", 0, 1)));
        CraftPlan plan = new CraftPlanner(ItemLookup.empty())
            .plan(stack("item:t", 0, 1), 1, new StockSnapshot(), catalog);
        assertFalse(plan.feasible);
        assertTrue(plan.steps.isEmpty());
        assertEquals(3, plan.missing.size());
        assertEquals("item:a", plan.missing.get(0).item.item.registryName());
        assertEquals(2, plan.missing.get(0).count);
        assertEquals("item:b", plan.missing.get(1).item.item.registryName());
        assertEquals(3, plan.missing.get(1).count);
        assertEquals("item:c", plan.missing.get(2).item.item.registryName());
        assertEquals(1, plan.missing.get(2).count);

        Fakes.TestCatalog duplicate = new Fakes.TestCatalog(ItemLookup.empty())
            .add(recipe("t", Arrays.asList(ing(pat("item:a", 0), 1), ing(pat("item:a", 0), 1)), stack("item:t", 0, 1)));
        CraftPlan dupPlan = new CraftPlanner(ItemLookup.empty())
            .plan(stack("item:t", 0, 1), 1, new StockSnapshot(), duplicate);
        assertFalse(dupPlan.feasible);
        assertEquals(1, dupPlan.missing.size());
        assertEquals(2, dupPlan.missing.get(0).count);
    }

    @Test
    public void missingAccountsForPartialIngredientStockButRootIsIncremental() {
        Fakes.TestCatalog catalog = new Fakes.TestCatalog(ItemLookup.empty())
            .add(recipe("a", Collections.singletonList(ing(pat("item:x", 0), 1)), stack("item:a", 0, 1)));
        CraftPlan plan = new CraftPlanner(ItemLookup.empty())
            .plan(stack("item:a", 0, 1), 5, StockSnapshot.of(stack("item:a", 0, 2), stack("item:x", 0, 3)), catalog);
        assertFalse(plan.feasible);
        assertEquals(1, plan.missing.size());
        assertEquals("item:x", plan.missing.get(0).item.item.registryName());
        assertEquals(2, plan.missing.get(0).count);

        CraftPlan enoughIngredients = new CraftPlanner(ItemLookup.empty())
            .plan(stack("item:a", 0, 1), 5, StockSnapshot.of(stack("item:a", 0, 2), stack("item:x", 0, 5)), catalog);
        assertTrue(enoughIngredients.feasible);
        assertEquals(5, enoughIngredients.steps.get(0).crafts);

        CraftPlan infeasible = new CraftPlanner(ItemLookup.empty()).plan(
            stack("item:a", 0, 1),
            5,
            StockSnapshot.of(stack("item:a", 0, 2)),
            new Fakes.TestCatalog(ItemLookup.empty()));
        assertFalse(infeasible.feasible);
        assertEquals(1, infeasible.missing.size());
        assertEquals(5, infeasible.missing.get(0).count);
    }

    @Test
    public void byproductsAreCreditedToLaterInputs() {
        Fakes.TestCatalog catalog = new Fakes.TestCatalog(ItemLookup.empty()).add(
            recipe(
                "a",
                Collections.singletonList(ing(pat("item:x", 0), 1)),
                stack("item:a", 0, 1),
                stack("item:b", 0, 1)),
            recipe("t", Arrays.asList(ing(pat("item:a", 0), 1), ing(pat("item:b", 0), 1)), stack("item:t", 0, 1)));
        CraftPlan plan = new CraftPlanner(ItemLookup.empty())
            .plan(stack("item:t", 0, 1), 1, StockSnapshot.of(stack("item:x", 0, 1)), catalog);
        assertTrue(plan.feasible);
        assertEquals(2, plan.steps.size());
        assertEquals("a", plan.steps.get(0).recipe.id);
        assertEquals(2, plan.steps.get(0).produces.size());
        assertEquals("t", plan.steps.get(1).recipe.id);
        assertEquals(2, plan.steps.get(1).consumes.size());
    }

    @Test
    public void recipeChoiceUsesFirstRecipeThatFullyPlans() {
        Fakes.TestCatalog catalog = new Fakes.TestCatalog(ItemLookup.empty()).add(
            recipe("bad", Collections.singletonList(ing(pat("item:missing", 0), 1)), stack("item:t", 0, 1)),
            recipe("good", Collections.singletonList(ing(pat("item:x", 0), 1)), stack("item:t", 0, 1)));
        CraftPlan plan = new CraftPlanner(ItemLookup.empty())
            .plan(stack("item:t", 0, 1), 1, StockSnapshot.of(stack("item:x", 0, 1)), catalog);
        assertTrue(plan.feasible);
        assertEquals(1, plan.steps.size());
        assertEquals("good", plan.steps.get(0).recipe.id);

        Fakes.TestCatalog firstWins = new Fakes.TestCatalog(ItemLookup.empty()).add(
            recipe("first", Collections.singletonList(ing(pat("item:x", 0), 1)), stack("item:t", 0, 1)),
            recipe("second", Collections.singletonList(ing(pat("item:y", 0), 1)), stack("item:t", 0, 1)));
        CraftPlan firstPlan = new CraftPlanner(ItemLookup.empty())
            .plan(stack("item:t", 0, 1), 1, StockSnapshot.of(stack("item:x", 0, 1), stack("item:y", 0, 1)), firstWins);
        assertTrue(firstPlan.feasible);
        assertEquals("first", firstPlan.steps.get(0).recipe.id);
    }

    @Test
    public void machineRecipesCarryMapAndDurationAndWildcardInputs() {
        Fakes.TestCatalog catalog = new Fakes.TestCatalog(ItemLookup.empty()).add(
            machineRecipe(
                "gt:gt.recipe.test:0",
                "gt.recipe.test",
                80,
                Arrays.asList(ing(pat("item:ore", -1), 1)),
                stack("item:ingot", 0, 2)));
        CraftPlan plan = new CraftPlanner(ItemLookup.empty())
            .plan(stack("item:ingot", 0, 1), 2, StockSnapshot.of(stack("item:ore", 3, 1)), catalog);
        assertTrue(plan.feasible);
        CraftStep step = plan.steps.get(0);
        assertEquals(RecipeDef.KIND_MACHINE, step.recipe.kind);
        assertEquals("gt.recipe.test", step.recipe.mapId);
        assertEquals(80, step.recipe.durationTicks);
        assertEquals(1, step.crafts);
        assertEquals(3, step.consumes.get(0).meta);
        assertEquals(2, step.produces.get(0).count);
    }

    @Test
    public void stepAndDepthBudgetsBoundPlanning() {
        // Chain A <- B <- C <- D with stock D: three steps to make A.
        List<RecipeDef> chain = new ArrayList<RecipeDef>();
        chain.add(recipe("c", Collections.singletonList(ing(pat("item:d", 0), 1)), stack("item:c", 0, 1)));
        chain.add(recipe("b", Collections.singletonList(ing(pat("item:c", 0), 1)), stack("item:b", 0, 1)));
        chain.add(recipe("a", Collections.singletonList(ing(pat("item:b", 0), 1)), stack("item:a", 0, 1)));
        Fakes.TestCatalog catalog = new Fakes.TestCatalog(ItemLookup.empty()).add(chain.toArray(new RecipeDef[0]));
        StockSnapshot stock = StockSnapshot.of(stack("item:d", 0, 1));

        CraftPlan normal = new CraftPlanner(ItemLookup.empty()).plan(stack("item:a", 0, 1), 1, stock, catalog);
        assertTrue(normal.feasible);
        assertEquals(3, normal.steps.size());

        CraftPlan stepLimited = new CraftPlanner(ItemLookup.empty(), 2, 32)
            .plan(stack("item:a", 0, 1), 1, stock, catalog);
        assertFalse(stepLimited.feasible);
        assertTrue(stepLimited.steps.isEmpty());

        CraftPlan depthLimited = new CraftPlanner(ItemLookup.empty(), 500, 2)
            .plan(stack("item:a", 0, 1), 1, stock, catalog);
        assertFalse(depthLimited.feasible);
        CraftPlan depthOk = new CraftPlanner(ItemLookup.empty(), 500, 3).plan(stack("item:a", 0, 1), 1, stock, catalog);
        assertTrue(depthOk.feasible);
    }

    @Test
    public void planJsonContainsTargetStepsAndMissing() {
        CraftPlan feasible = new CraftPlanner(ItemLookup.empty())
            .plan(stack(STICKS, 0, 1), 4, StockSnapshot.of(stack(LOG, 0, 1)), vanillaChain().catalog);
        JsonObject json = CraftViews.plan(feasible, ItemLookup.empty());
        assertEquals(
            "minecraft:stick*4",
            json.get("item")
                .getAsString());
        assertEquals(
            4,
            json.get("count")
                .getAsInt());
        assertTrue(
            json.get("feasible")
                .getAsBoolean());
        assertEquals(
            2,
            json.getAsJsonArray("steps")
                .size());
        assertFalse(json.has("missing"));
        JsonArray firstStep = json.getAsJsonArray("steps")
            .get(0)
            .getAsJsonArray();
        assertEquals(4, firstStep.size());
        assertEquals(
            "vanilla:planks",
            firstStep.get(0)
                .getAsString());
        assertEquals(
            1,
            firstStep.get(1)
                .getAsInt());
        JsonArray consumes = firstStep.get(2)
            .getAsJsonArray();
        assertNotNull(consumes);
        assertEquals(1, consumes.size());
        assertEquals(
            "minecraft:log",
            consumes.get(0)
                .getAsString());
        assertEquals(
            "minecraft:planks*4",
            firstStep.get(3)
                .getAsJsonArray()
                .get(0)
                .getAsString());

        CraftPlan infeasible = new CraftPlanner(ItemLookup.empty())
            .plan(stack(STICKS, 0, 1), 4, new StockSnapshot(), vanillaChain().catalog);
        JsonObject bad = CraftViews.plan(infeasible, ItemLookup.empty());
        assertFalse(
            bad.get("feasible")
                .getAsBoolean());
        assertEquals(
            0,
            bad.getAsJsonArray("steps")
                .size());
        assertEquals(
            1,
            bad.getAsJsonArray("missing")
                .size());
        JsonArray missing = bad.getAsJsonArray("missing")
            .get(0)
            .getAsJsonArray();
        assertEquals(
            "minecraft:log",
            missing.get(0)
                .getAsString());
        assertEquals(
            1,
            missing.get(1)
                .getAsInt());
    }
}
