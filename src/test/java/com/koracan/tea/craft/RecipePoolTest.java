package com.koracan.tea.craft;

import static com.koracan.tea.craft.Fakes.stack;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Collections;
import java.util.List;

import org.junit.Test;

import com.koracan.tea.model.ErrorCodes;
import com.koracan.tea.model.ItemLookup;
import com.koracan.tea.model.TeaException;

public class RecipePoolTest {

    private static RecipeDef recipe(String id, String in, String out) {
        return new RecipeDef(
            id,
            RecipeDef.KIND_VANILLA,
            null,
            Collections.singletonList(new Ingredient(new ItemPattern(in, 0), 1)),
            Collections.singletonList(stack(out, 0, 1)),
            0);
    }

    private static Fakes.TestCatalog catalog() {
        return new Fakes.TestCatalog(ItemLookup.empty())
            .add(recipe("r1", "item:a", "item:b"), recipe("r2", "item:b", "item:c"));
    }

    @Test
    public void poolContainsOnlyFavoritesInOrderAndResolvesCatalog() {
        Fakes.TestCatalog lookup = catalog();
        RecipePool pool = new RecipePool(lookup, null, ItemLookup.empty());
        assertTrue(
            pool.ids()
                .isEmpty());
        assertTrue(pool.add("r2"));
        assertTrue(pool.add("r1"));
        assertFalse(pool.add("r1"));
        assertEquals(java.util.Arrays.asList("r2", "r1"), pool.ids());

        RecipeCatalog favorites = pool.catalog();
        List<RecipeDef> all = new java.util.ArrayList<RecipeDef>(favorites.allRecipes());
        assertEquals(2, all.size());
        assertEquals("r2", all.get(0).id);
        assertEquals("r1", all.get(1).id);
        assertNotNull(favorites.recipeById("r1"));
        assertEquals(
            1,
            favorites.recipesFor(stack("item:b", 0, 1))
                .size());

        assertTrue(pool.remove("r2"));
        assertFalse(pool.remove("r2"));
        assertEquals(
            1,
            pool.ids()
                .size());
        assertEquals(1, pool.clear());
        assertTrue(
            pool.ids()
                .isEmpty());
    }

    @Test
    public void poolPersistsAndReloadsFromFile() throws Exception {
        File file = File.createTempFile("tea-pool-", ".json");
        try {
            RecipePool pool = new RecipePool(catalog(), file, ItemLookup.empty());
            pool.add("r1");
            pool.add("r2");
            String json = new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8);
            assertTrue(json.contains("r1"));
            assertTrue(json.contains("r2"));

            RecipePool reloaded = new RecipePool(catalog(), file, ItemLookup.empty());
            assertEquals(java.util.Arrays.asList("r1", "r2"), reloaded.ids());

            // External edit is applied on reload().
            Files.write(file.toPath(), "{\"version\":1,\"recipes\":[\"r2\"]}".getBytes(StandardCharsets.UTF_8));
            assertEquals(
                2,
                reloaded.ids()
                    .size());
            reloaded.reload();
            assertEquals(Collections.singletonList("r2"), reloaded.ids());
            assertEquals(
                1,
                reloaded.resolvedRecipes()
                    .size());
        } finally {
            file.delete();
        }
    }

    @Test
    public void unknownIdsStayInPoolAndAreReportedUnresolved() {
        RecipePool pool = new RecipePool(catalog(), null, ItemLookup.empty());
        pool.add("r1");
        pool.add("vanilla:missing");
        assertEquals(
            2,
            pool.ids()
                .size());
        assertEquals(Collections.singletonList("vanilla:missing"), pool.unresolvedIds());
        assertEquals(
            1,
            pool.resolvedRecipes()
                .size());
        assertEquals(
            "r1",
            pool.resolvedRecipes()
                .get(0).id);
        // The unresolved entry does not leak into the planning catalog.
        assertEquals(
            1,
            pool.catalog()
                .allRecipes()
                .size());
    }

    @Test
    public void allRecipesSeedHelperCopiesEveryCatalogRecipe() {
        RecipePool seeded = RecipePool.withAllRecipes(catalog(), ItemLookup.empty());
        assertEquals(java.util.Arrays.asList("r1", "r2"), seeded.ids());
    }

    @Test
    public void machineFavoritesAreListedButExcludedFromCraftingCatalog() {
        Fakes.TestCatalog lookup = catalog().add(
            new RecipeDef(
                "gt:press:0",
                RecipeDef.KIND_MACHINE,
                "gt.recipe.press",
                Collections.singletonList(new Ingredient(new ItemPattern("item:c", 0), 1)),
                Collections.singletonList(stack("item:d", 0, 1)),
                20));
        RecipePool pool = new RecipePool(lookup, null, ItemLookup.empty());
        assertTrue(pool.add("gt:press:0"));
        assertTrue(pool.add("r1"));
        assertEquals(java.util.Arrays.asList("gt:press:0", "r1"), pool.ids());
        assertEquals(
            2,
            pool.resolvedRecipes()
                .size());
        assertTrue(
            pool.unresolvedIds()
                .isEmpty());

        RecipeCatalog favorites = pool.catalog();
        List<RecipeDef> all = new java.util.ArrayList<RecipeDef>(favorites.allRecipes());
        assertEquals(1, all.size());
        assertEquals("r1", all.get(0).id);
        assertTrue(
            favorites.recipesFor(stack("item:d", 0, 1))
                .isEmpty());
        assertTrue(favorites.recipeById("gt:press:0") == null);
    }

    @Test
    public void failedFileWriteRollsBackPoolAndReportsRollbackNote() throws Exception {
        File blocker = File.createTempFile("tea-pool-blocker-", ".tmp");
        File blocked = new File(blocker, "tea-pool.json");
        try {
            RecipePool pool = new RecipePool(catalog(), blocked, ItemLookup.empty());
            try {
                pool.add("r1");
                fail("expected write failure");
            } catch (TeaException e) {
                assertEquals(ErrorCodes.INTERNAL, e.code);
                assertTrue(
                    e.getMessage(),
                    e.getMessage()
                        .contains("rolled back"));
            }
            assertTrue(
                pool.ids()
                    .isEmpty());
            assertTrue(blocker.isFile());
        } finally {
            blocker.delete();
        }
    }
}
