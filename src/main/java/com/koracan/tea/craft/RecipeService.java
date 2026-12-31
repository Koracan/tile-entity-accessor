package com.koracan.tea.craft;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;

import com.koracan.tea.model.ErrorCodes;
import com.koracan.tea.model.ItemLookup;
import com.koracan.tea.model.ItemQuery;
import com.koracan.tea.model.ItemStackData;
import com.koracan.tea.rpc.RpcException;

public final class RecipeService {

    public static final int DEFAULT_FIND_LIMIT = 50;
    public static final int MAX_FIND_LIMIT = 200;
    private static final String DIRECTION_USES = "uses";

    private final RecipeCatalog lookupCatalog;
    private final RecipePool pool;
    private final ItemLookup lookup;

    public RecipeService(RecipeCatalog lookupCatalog, RecipePool pool, ItemLookup lookup) {
        if (lookupCatalog == null) throw new IllegalArgumentException("lookupCatalog must not be null");
        if (pool == null) throw new IllegalArgumentException("pool must not be null");
        this.lookupCatalog = lookupCatalog;
        this.pool = pool;
        this.lookup = lookup == null ? ItemLookup.empty() : lookup;
    }

    public CraftResults.RecipeFind find(CraftRequests.RecipeFind request) {
        int limit = request.limit > MAX_FIND_LIMIT ? MAX_FIND_LIMIT : request.limit;
        boolean uses = DIRECTION_USES.equals(request.direction);
        ItemQuery.Compiled compiledQuery = lookup.compile(request.item);
        LinkedHashMap<String, RecipeDef> found = new LinkedHashMap<String, RecipeDef>();
        List<ItemStackData> matching = lookupCatalog.matchingPrototypes(compiledQuery, uses);
        if (matching != null) {
            if (uses) {
                List<RecipeDef> recipes = lookupCatalog.recipesUsingPrototypes(matching);
                if (recipes != null) {
                    for (RecipeDef recipe : recipes) {
                        if (recipe == null || !matchesRecipeFilter(recipe, request.kind, request.mapId)) continue;
                        if (!found.containsKey(recipe.id)) found.put(recipe.id, recipe);
                    }
                }
            } else {
                for (ItemStackData proto : matching) {
                    if (proto == null) continue;
                    List<RecipeDef> recipes = lookupCatalog.recipesFor(proto);
                    if (recipes == null) continue;
                    for (RecipeDef recipe : recipes) {
                        if (recipe == null || !matchesRecipeFilter(recipe, request.kind, request.mapId)) continue;
                        if (!found.containsKey(recipe.id)) found.put(recipe.id, recipe);
                    }
                }
            }
        }
        if (uses) {
            String canonicalOre = lookup.canonicalOreName(request.item);
            if (canonicalOre != null) {
                List<RecipeDef> oreRecipes = lookupCatalog.recipesUsingOre(canonicalOre);
                if (oreRecipes != null) {
                    for (RecipeDef recipe : oreRecipes) {
                        if (recipe == null || !matchesRecipeFilter(recipe, request.kind, request.mapId)) continue;
                        if (!found.containsKey(recipe.id)) found.put(recipe.id, recipe);
                    }
                }
            }
        }
        List<RecipeDef> emitted = new ArrayList<RecipeDef>();
        for (RecipeDef recipe : found.values()) {
            if (emitted.size() >= limit) break;
            emitted.add(recipe);
        }
        return new CraftResults.RecipeFind(emitted, found.size(), limit);
    }

    private static boolean matchesRecipeFilter(RecipeDef recipe, String kind, String mapId) {
        if (kind != null && !kind.equals(recipe.kind)) return false;
        if (mapId != null && !mapId.equals(recipe.mapId)) return false;
        return true;
    }

    public RecipeDef get(CraftRequests.RecipeId request) {
        RecipeDef recipe = lookupCatalog.recipeById(request.recipeId);
        if (recipe == null) throw new RpcException(ErrorCodes.NOT_FOUND, "Unknown recipe id: " + request.recipeId);
        return recipe;
    }

    public boolean isFavorite(String recipeId) {
        return pool.contains(recipeId);
    }

    public CraftResults.PoolList poolList() {
        return new CraftResults.PoolList(pool.resolvedRecipes(), pool.unresolvedIds());
    }

    public CraftResults.PoolAdd poolAdd(CraftRequests.RecipeId request) {
        RecipeDef recipe = lookupCatalog.recipeById(request.recipeId);
        if (recipe == null) throw new RpcException(ErrorCodes.NOT_FOUND, "Unknown recipe id: " + request.recipeId);
        return new CraftResults.PoolAdd(request.recipeId, pool.add(request.recipeId));
    }

    public CraftResults.PoolRemove poolRemove(CraftRequests.RecipeId request) {
        return new CraftResults.PoolRemove(request.recipeId, pool.remove(request.recipeId));
    }

    public CraftResults.PoolClear poolClear() {
        return new CraftResults.PoolClear(pool.clear());
    }

    public CraftResults.PoolReload poolReload() {
        pool.reload();
        return new CraftResults.PoolReload(
            pool.ids()
                .size(),
            pool.unresolvedIds());
    }
}
