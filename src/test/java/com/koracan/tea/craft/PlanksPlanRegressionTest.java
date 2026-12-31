package com.koracan.tea.craft;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import org.junit.Assert;
import org.junit.Test;

import com.koracan.tea.model.ItemLookup;
import com.koracan.tea.model.ItemStackData;

public class PlanksPlanRegressionTest {

    private static ItemStackData stack(String item, int meta, int count, String display) {
        return new ItemStackData(item, meta, count, display, null, "");
    }

    private static RecipeDef recipe(String id, int outCount, Ingredient... inputs) {
        return new RecipeDef(
            id,
            RecipeDef.KIND_VANILLA,
            null,
            Arrays.asList(inputs),
            Collections.singletonList(stack("minecraft:planks", 0, outCount, "Oak Wood Planks")),
            0);
    }

    @Test
    public void oakPlanksFromOakLogAfterFailingCandidates() {
        List<RecipeDef> recipes = new ArrayList<RecipeDef>();
        recipes.add(
            recipe(
                "giant",
                64,
                new Ingredient(Collections.singletonList(new ItemPattern("TwilightForest:tile.GiantLog", 0)), 1)));
        recipes.add(
            recipe(
                "steve",
                2,
                new Ingredient(Collections.singletonList(new ItemPattern("StevesCarts:ModuleComponents", 72)), 1)));
        recipes.add(
            recipe(
                "saw",
                4,
                new Ingredient(
                    Arrays.asList(
                        new ItemPattern("ggfab:gt.ggfab.d1", 7),
                        new ItemPattern("gregtech:gt.metatool.01", 10)),
                    1),
                new Ingredient(Collections.singletonList(new ItemPattern("minecraft:log", 0)), 1)));
        recipes.add(
            recipe("direct", 2, new Ingredient(Collections.singletonList(new ItemPattern("minecraft:log", 0)), 1)));
        RecipeCatalog catalog = new RecipeCatalog() {

            @Override
            public List<RecipeDef> recipesFor(ItemStackData target) {
                return recipes;
            }

            @Override
            public java.util.Collection<ItemStackData> knownItems() {
                return Collections.emptyList();
            }
        };
        StockSnapshot stock = new StockSnapshot();
        stock.add(stack("minecraft:log", 0, 4, "Oak Wood"));
        CraftPlan plan = new CraftPlanner(ItemLookup.empty())
            .plan(stack("minecraft:planks", 0, 1, "Oak Wood Planks"), 1, stock, catalog);
        Assert.assertTrue("feasible: " + plan.missing, plan.feasible);
        Assert.assertEquals(1, plan.steps.size());
    }
}
