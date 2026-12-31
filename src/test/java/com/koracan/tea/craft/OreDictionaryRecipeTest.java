package com.koracan.tea.craft;

import static com.koracan.tea.craft.Fakes.stack;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import org.junit.Before;
import org.junit.Test;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.koracan.tea.model.FakeOreDictionary;
import com.koracan.tea.model.ItemLookup;
import com.koracan.tea.model.ItemNameIndex;
import com.koracan.tea.model.ItemRegistryLookup;
import com.koracan.tea.model.ItemStackData;

public class OreDictionaryRecipeTest {

    private ItemLookup lookup;

    @Before
    public void setUp() {
        FakeOreDictionary oreDictionary = new FakeOreDictionary();
        oreDictionary.register("ingotIron", "minecraft:iron_ingot", 0);
        oreDictionary.register("ingotIron", "mod:iron_ingot_alt", 0);
        oreDictionary.register("plankWood", new ItemStackData("minecraft:planks", -1, 1, "", null, ""));
        lookup = new ItemLookup(ItemNameIndex.empty(), oreDictionary, ItemRegistryLookup.NONE);
    }

    private static RecipeDef recipe(String id, ItemPattern input, int inputCount, ItemStackData output) {
        return new RecipeDef(
            id,
            RecipeDef.KIND_VANILLA,
            null,
            Collections.singletonList(new Ingredient(input, inputCount)),
            Collections.singletonList(output),
            0);
    }

    @Test
    public void orePatternMatchesMembersAndRecipeUsesReportsOreInputs() {
        ItemPattern pattern = ItemPattern.ore("ingotIron");
        assertTrue(pattern.isOre());
        assertEquals("ore:ingotIron", pattern.key());
        assertTrue(pattern.matches(stack("minecraft:iron_ingot", 0, 1), lookup));
        assertTrue(pattern.matches(stack("mod:iron_ingot_alt", 0, 1), lookup));
        assertFalse(pattern.matches(stack("minecraft:coal", 0, 1), lookup));
        assertTrue(
            ItemPattern.ore("plankWood")
                .matches(stack("minecraft:planks", 3, 1), lookup));

        RecipeDef recipe = new RecipeDef(
            "gt:test:0",
            RecipeDef.KIND_MACHINE,
            "gt.recipe.test",
            Collections.singletonList(new Ingredient(pattern, 2, false)),
            Collections.singletonList(stack("item:plate", 0, 1)),
            20);
        assertTrue(recipe.uses(stack("minecraft:iron_ingot", 0, 1), lookup));
        assertTrue(recipe.uses(stack("mod:iron_ingot_alt", 0, 1), lookup));
        assertFalse(recipe.uses(stack("minecraft:coal", 0, 1), lookup));
        assertTrue(recipe.usesOre("ingotIron"));
        assertTrue(recipe.usesOre("INGOTIRON"));
        assertFalse(recipe.usesOre("ingotGold"));
    }

    @Test
    public void recipeIndexFindsRecipesUsingOreMembersAndOreNames() {
        RecipeIndex index = new RecipeIndex(lookup);
        RecipeDef recipe = recipe("r1", ItemPattern.ore("ingotIron"), 1, stack("item:gear", 0, 1));
        index.add(recipe);

        List<ItemStackData> knownInputs = new ArrayList<ItemStackData>(index.knownInputItems());
        assertEquals(2, knownInputs.size());
        List<RecipeDef> usingIron = index.recipesUsing(stack("minecraft:iron_ingot", 0, 1));
        assertEquals(1, usingIron.size());
        assertNotNull(usingIron.get(0));
        assertEquals("r1", usingIron.get(0).id);
        assertEquals(
            1,
            index.recipesUsing(stack("mod:iron_ingot_alt", 0, 1))
                .size());
        assertEquals(
            0,
            index.recipesUsing(stack("minecraft:coal", 0, 1))
                .size());
        assertEquals(
            1,
            index.recipesUsingOre("ingotIron")
                .size());
        assertEquals(
            0,
            index.recipesUsingOre("ingotGold")
                .size());
    }

    @Test
    public void plannerConsumesMatchingOreMemberStock() {
        Fakes.TestCatalog catalog = new Fakes.TestCatalog(lookup)
            .add(recipe("r1", ItemPattern.ore("ingotIron"), 2, stack("item:gear", 0, 1)));
        CraftPlan plan = new CraftPlanner(lookup)
            .plan(stack("item:gear", 0, 1), 1, StockSnapshot.of(stack("minecraft:iron_ingot", 0, 2)), catalog);
        assertTrue(plan.feasible);
        assertEquals(1, plan.steps.size());
        assertEquals(1, plan.steps.get(0).consumes.size());
        assertEquals("minecraft:iron_ingot", plan.steps.get(0).consumes.get(0).item.registryName());
        assertEquals(2, plan.steps.get(0).consumes.get(0).count);
    }

    @Test
    public void plannerCanCraftAnOreMemberWhenNoMemberStockExists() {
        ItemStackData rawIron = stack("minecraft:raw_iron", 0, 1);
        Fakes.TestCatalog catalog = new Fakes.TestCatalog(lookup).add(
            recipe("vanilla:gear", ItemPattern.ore("ingotIron"), 1, stack("item:gear", 0, 1)),
            recipe("vanilla:iron", new ItemPattern("minecraft:raw_iron", 0), 1, stack("minecraft:iron_ingot", 0, 1)));
        CraftPlan plan = new CraftPlanner(lookup).plan(stack("item:gear", 0, 1), 1, StockSnapshot.of(rawIron), catalog);
        assertTrue(plan.feasible);
        assertEquals(2, plan.steps.size());
        assertEquals("vanilla:iron", plan.steps.get(0).recipe.id);
        assertEquals("vanilla:gear", plan.steps.get(1).recipe.id);
        assertEquals("minecraft:iron_ingot", plan.steps.get(1).consumes.get(0).item.registryName());
        assertEquals(1, plan.steps.get(1).consumes.get(0).count);
    }

    @Test
    public void plannerReportsMissingOreDictionaryInsteadOfExpandedItems() {
        Fakes.TestCatalog catalog = new Fakes.TestCatalog(lookup)
            .add(recipe("r1", ItemPattern.ore("ingotIron"), 2, stack("item:gear", 0, 1)));
        CraftPlan plan = new CraftPlanner(lookup).plan(stack("item:gear", 0, 1), 1, new StockSnapshot(), catalog);
        assertFalse(plan.feasible);
        assertEquals(1, plan.missing.size());
        MissingItem missing = plan.missing.get(0);
        assertNull(missing.item);
        assertEquals("ingotIron", missing.ore);
        assertEquals(2, missing.count);
        JsonObject json = CraftViews.plan(plan, lookup);
        JsonArray missingJson = json.getAsJsonArray("missing")
            .get(0)
            .getAsJsonArray();
        assertEquals(
            "#ingotIron",
            missingJson.get(0)
                .getAsString());
        assertEquals(
            2,
            missingJson.get(1)
                .getAsInt());
        assertEquals(2, missingJson.size());
    }
}
