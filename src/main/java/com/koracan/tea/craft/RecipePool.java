package com.koracan.tea.craft;

import java.io.File;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import com.koracan.tea.model.ErrorCodes;
import com.koracan.tea.model.ItemLookup;
import com.koracan.tea.model.ItemQuery;
import com.koracan.tea.model.ItemStackData;
import com.koracan.tea.world.WriteTransaction;
import com.koracan.tea.world.WriteTransactionException;

public final class RecipePool {

    private static final Logger LOG = LogManager.getLogger("tea");

    private final RecipeCatalog lookup;
    private final ItemLookup itemLookup;
    private final File file;
    private final RecipePoolStore store;
    private final LinkedHashSet<String> ids = new LinkedHashSet<String>();

    public RecipePool(RecipeCatalog lookup, File file, ItemLookup itemLookup) {
        if (lookup == null) throw new IllegalArgumentException("lookup catalog must not be null");
        this.lookup = lookup;
        this.itemLookup = itemLookup;
        this.file = file;
        this.store = file == null ? null : new RecipePoolStore(file);
        load();
    }

    public static RecipePool withAllRecipes(RecipeCatalog lookup, ItemLookup itemLookup) {
        RecipePool pool = new RecipePool(lookup, null, itemLookup);
        Collection<RecipeDef> recipes = lookup.allRecipes();
        if (recipes != null) {
            for (RecipeDef recipe : recipes) {
                if (recipe != null) pool.ids.add(recipe.id);
            }
        }
        return pool;
    }

    public File file() {
        return file;
    }

    public synchronized void reload() {
        load();
    }

    public synchronized List<String> ids() {
        return new ArrayList<String>(ids);
    }

    public synchronized boolean contains(String id) {
        return id != null && ids.contains(id);
    }

    public synchronized boolean add(String id) {
        if (id == null || id.trim()
            .isEmpty()) throw new IllegalArgumentException("recipe id must not be empty");
        if (ids.contains(id)) return false;
        mutate("add recipe to pool", new ArrayList<String>(ids), () -> ids.add(id));
        return true;
    }

    public synchronized boolean remove(String id) {
        if (id == null || !ids.contains(id)) return false;
        mutate("remove recipe from pool", new ArrayList<String>(ids), () -> ids.remove(id));
        return true;
    }

    public synchronized int clear() {
        int removed = ids.size();
        if (removed > 0) {
            mutate("clear recipe pool", new ArrayList<String>(ids), () -> ids.clear());
        }
        return removed;
    }

    public synchronized List<RecipeDef> resolvedRecipes() {
        List<RecipeDef> resolved = new ArrayList<RecipeDef>();
        for (String id : ids) {
            RecipeDef recipe = lookup.recipeById(id);
            if (recipe != null) resolved.add(recipe);
        }
        return resolved;
    }

    public synchronized List<String> unresolvedIds() {
        List<String> unresolved = new ArrayList<String>();
        for (String id : ids) {
            if (lookup.recipeById(id) == null) unresolved.add(id);
        }
        return unresolved;
    }

    public synchronized RecipeCatalog catalog() {
        List<RecipeDef> workbench = new ArrayList<RecipeDef>();
        for (RecipeDef recipe : resolvedRecipes()) {
            if (!recipe.isMachine()) workbench.add(recipe);
        }
        return new FavoriteCatalog(workbench, itemLookup);
    }

    private void mutate(String description, List<String> previousIds, Runnable mutation) {
        try (WriteTransaction transaction = new WriteTransaction()) {
            transaction.apply(description, mutation, () -> replaceIds(previousIds));
            if (store != null) {
                final RecipePoolStore.Snapshot[] snapshot = new RecipePoolStore.Snapshot[1];
                transaction.apply("write recipe pool file", () -> {
                    snapshot[0] = store.snapshot();
                    store.write(store.render(ids));
                }, () -> store.restore(snapshot[0]));
            }
            transaction.commit();
        } catch (WriteTransactionException failure) {
            throw failure.toTeaException(ErrorCodes.INTERNAL, "Failed to update recipe pool");
        }
    }

    private void replaceIds(List<String> replacement) {
        ids.clear();
        ids.addAll(replacement);
    }

    private void load() {
        ids.clear();
        if (store == null) return;
        try {
            ids.addAll(store.load());
        } catch (Exception e) {
            LOG.warn("Failed to read recipe pool {}: {}", file, e.getMessage());
            ids.clear();
        }
    }

    private static final class FavoriteCatalog implements RecipeCatalog {

        private final RecipeIndex index;

        FavoriteCatalog(List<RecipeDef> recipes, ItemLookup itemLookup) {
            this.index = new RecipeIndex(itemLookup);
            if (recipes != null) {
                for (RecipeDef recipe : recipes) index.add(recipe);
            }
        }

        @Override
        public List<RecipeDef> recipesFor(ItemStackData target) {
            return index.recipesFor(target);
        }

        @Override
        public Collection<ItemStackData> knownItems() {
            return index.knownItems();
        }

        @Override
        public Collection<ItemStackData> knownInputItems() {
            return index.knownInputItems();
        }

        @Override
        public List<ItemStackData> matchingPrototypes(ItemQuery.Compiled query, boolean usesInputs) {
            return index.findMatchingPrototypes(query, usesInputs);
        }

        @Override
        public List<RecipeDef> recipesUsing(ItemStackData target) {
            return index.recipesUsing(target);
        }

        @Override
        public List<RecipeDef> recipesUsingOre(String oreName) {
            return index.recipesUsingOre(oreName);
        }

        @Override
        public List<RecipeDef> recipesUsingPrototypes(List<ItemStackData> targets) {
            return index.findRecipesUsingPrototypes(targets);
        }

        @Override
        public Collection<RecipeDef> allRecipes() {
            return index.allRecipes();
        }

        @Override
        public RecipeDef recipeById(String id) {
            return index.recipeById(id);
        }
    }
}
