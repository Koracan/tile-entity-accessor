package com.koracan.tea.craft;

import static com.koracan.tea.craft.Fakes.stack;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import org.junit.Test;

import com.koracan.tea.model.ItemLookup;
import com.koracan.tea.model.ItemStackData;

public class CompositeRecipeCatalogTest {

    @Test
    public void recipesAndKnownItemsRespectCatalogOrderAndDedupePrototypes() {
        Fakes.TestCatalog a = new Fakes.TestCatalog(ItemLookup.empty()).add(
            new RecipeDef(
                "r1",
                RecipeDef.KIND_VANILLA,
                null,
                Collections.singletonList(new Ingredient(new ItemPattern("item:x", 0), 1)),
                Collections.singletonList(stack("item:z", 0, 1)),
                0));
        Fakes.TestCatalog b = new Fakes.TestCatalog(ItemLookup.empty()).add(
            new RecipeDef(
                "r2",
                RecipeDef.KIND_MACHINE,
                "gt.recipe.test",
                Collections.singletonList(new Ingredient(new ItemPattern("item:x", 0), 1)),
                Collections.singletonList(stack("item:z", 0, 2)),
                20),
            new RecipeDef(
                "r3",
                RecipeDef.KIND_VANILLA,
                null,
                Collections.singletonList(new Ingredient(new ItemPattern("item:x", 0), 1)),
                Collections.singletonList(stack("item:w", 0, 1)),
                0));
        CompositeRecipeCatalog composite = new CompositeRecipeCatalog(a, b);

        List<RecipeDef> recipes = composite.recipesFor(stack("item:z", 0, 1));
        assertEquals(2, recipes.size());
        assertEquals("r1", recipes.get(0).id);
        assertEquals("r2", recipes.get(1).id);

        List<ItemStackData> known = new java.util.ArrayList<ItemStackData>(composite.knownItems());
        assertEquals(2, known.size());
        assertEquals("item:z", known.get(0).item);
        assertEquals("item:w", known.get(1).item);
        assertTrue(
            composite.knownRecipeMaps()
                .isEmpty());
        assertEquals(
            3,
            composite.recipesUsing(stack("item:x", 0, 1))
                .size());
        assertEquals(
            1,
            composite.knownInputItems()
                .size());
    }

    @Test
    public void recipeIndexMatchesWildcardTargetMetaAndCaches() {
        RecipeIndex index = new RecipeIndex(ItemLookup.empty());
        index.add(
            new RecipeDef(
                "r0",
                RecipeDef.KIND_VANILLA,
                null,
                Collections.singletonList(new Ingredient(new ItemPattern("item:x", 0), 1)),
                Collections.singletonList(stack("minecraft:planks", 0, 4)),
                0));
        index.add(
            new RecipeDef(
                "r1",
                RecipeDef.KIND_VANILLA,
                null,
                Collections.singletonList(new Ingredient(new ItemPattern("item:x", 0), 1)),
                Collections.singletonList(stack("minecraft:planks", 1, 4)),
                0));
        assertEquals(
            1,
            index.recipesFor(stack("minecraft:planks", 0, 1))
                .size());
        assertEquals(
            1,
            index.recipesFor(stack("minecraft:planks", 1, 1))
                .size());
        assertEquals(
            2,
            index.recipesFor(new ItemStackData("minecraft:planks", -1, 1, "", null, ""))
                .size());
        assertEquals(
            0,
            index.recipesFor(stack("minecraft:planks", 2, 1))
                .size());
        // Cached result is returned again.
        assertEquals(
            index.recipesFor(stack("minecraft:planks", 0, 1))
                .get(0),
            index.recipesFor(stack("minecraft:planks", 0, 1))
                .get(0));
        assertEquals(
            Arrays.asList("r0"),
            Collections.singletonList(
                index.recipesFor(stack("minecraft:planks", 0, 1))
                    .get(0).id));
        assertEquals(
            2,
            index.recipesUsing(stack("item:x", -1, 1))
                .size());
        assertEquals(
            0,
            index.recipesUsing(stack("item:x", 7, 1))
                .size());
        assertEquals(
            0,
            index.recipesUsing(stack("item:nope", 0, 1))
                .size());
    }
}
