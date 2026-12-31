package com.koracan.tea.craft;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.io.Reader;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.koracan.tea.model.ItemLookup;
import com.koracan.tea.model.ItemQuery;
import com.koracan.tea.model.ItemStackData;

/**
 * Ordered collection of recipe ids explicitly favorited by the user. Recursive crafting plans are restricted to the
 * recipes in this pool; the global recipe catalog is only used to look up ids and resolve definitions. When a file
 * is supplied the pool is persisted as JSON and reloads on startup.
 */
public final class RecipePool {

    private static final Logger LOG = LogManager.getLogger("tea");
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting()
        .disableHtmlEscaping()
        .create();

    private final RecipeCatalog lookup;
    private final ItemLookup itemLookup;
    private final File file;
    private final LinkedHashSet<String> ids = new LinkedHashSet<String>();

    public RecipePool(RecipeCatalog lookup, File file, ItemLookup itemLookup) {
        if (lookup == null) throw new IllegalArgumentException("lookup catalog must not be null");
        this.lookup = lookup;
        this.itemLookup = itemLookup;
        this.file = file;
        load();
    }

    /** Creates an in-memory pool containing every recipe of the given catalog (helper for tests). */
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

    /** Re-reads the backing file, discarding any unsaved in-memory state. No-op for an in-memory pool. */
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
        if (!ids.add(id)) return false;
        save();
        return true;
    }

    public synchronized boolean remove(String id) {
        if (id == null || !ids.remove(id)) return false;
        save();
        return true;
    }

    public synchronized int clear() {
        int removed = ids.size();
        if (removed > 0) {
            ids.clear();
            save();
        }
        return removed;
    }

    /** Resolved recipe definitions in favorite order; ids not present in the catalog are skipped. */
    public synchronized List<RecipeDef> resolvedRecipes() {
        List<RecipeDef> resolved = new ArrayList<RecipeDef>();
        for (String id : ids) {
            RecipeDef recipe = lookup.recipeById(id);
            if (recipe != null) resolved.add(recipe);
        }
        return resolved;
    }

    /** Favorite ids that currently cannot be resolved against the lookup catalog. */
    public synchronized List<String> unresolvedIds() {
        List<String> unresolved = new ArrayList<String>();
        for (String id : ids) {
            if (lookup.recipeById(id) == null) unresolved.add(id);
        }
        return unresolved;
    }

    /**
     * A catalog view exposing only the resolved crafting-table favorite recipes. Machine recipes may remain in the
     * pool for browsing, but recursive crafting is restricted to workbench recipes.
     */
    public synchronized RecipeCatalog catalog() {
        List<RecipeDef> workbench = new ArrayList<RecipeDef>();
        for (RecipeDef recipe : resolvedRecipes()) {
            if (!recipe.isMachine()) workbench.add(recipe);
        }
        return new FavoriteCatalog(workbench, itemLookup);
    }

    private void load() {
        ids.clear();
        if (file == null || !file.isFile()) return;
        try (Reader reader = new InputStreamReader(new FileInputStream(file), StandardCharsets.UTF_8)) {
            JsonElement root = new JsonParser().parse(reader);
            JsonElement list = root;
            if (root != null && root.isJsonObject()) {
                JsonObject object = root.getAsJsonObject();
                list = object.get("recipes");
            }
            if (list != null && list.isJsonArray()) {
                for (JsonElement element : list.getAsJsonArray()) {
                    if (element == null || !element.isJsonPrimitive()) continue;
                    String id = element.getAsString();
                    if (id != null && !id.trim()
                        .isEmpty()) ids.add(id);
                }
            }
        } catch (Exception e) {
            LOG.warn("Failed to read recipe pool {}: {}", file, e.getMessage());
            ids.clear();
        }
    }

    private void save() {
        if (file == null) return;
        try {
            File parent = file.getParentFile();
            if (parent != null && !parent.isDirectory() && !parent.mkdirs()) {
                LOG.warn("Failed to create recipe pool directory {}", parent);
            }
            JsonObject root = new JsonObject();
            root.addProperty("version", 1);
            JsonArray recipes = new JsonArray();
            for (String id : ids) recipes.add(new com.google.gson.JsonPrimitive(id));
            root.add("recipes", recipes);
            try (Writer writer = new OutputStreamWriter(new FileOutputStream(file), StandardCharsets.UTF_8)) {
                GSON.toJson(root, writer);
            }
        } catch (Exception e) {
            LOG.warn("Failed to save recipe pool {}: {}", file, e.getMessage());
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
