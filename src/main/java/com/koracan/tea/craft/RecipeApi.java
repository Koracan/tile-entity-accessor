package com.koracan.tea.craft;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;
import com.koracan.tea.model.CompactStacks;
import com.koracan.tea.model.ErrorCodes;
import com.koracan.tea.model.ItemLookup;
import com.koracan.tea.model.ItemQueryText;
import com.koracan.tea.model.TeaException;
import com.koracan.tea.rpc.ApiModule;
import com.koracan.tea.rpc.ApiRegistry;
import com.koracan.tea.rpc.Params;
import com.koracan.tea.rpc.RpcContext;
import com.koracan.tea.rpc.RpcException;
import com.koracan.tea.rpc.RpcMethod;

public final class RecipeApi implements ApiModule {

    private final RecipeService service;
    private final ItemLookup lookup;

    public RecipeApi(RecipeCatalog lookupCatalog, RecipePool pool, ItemLookup lookup) {
        this.lookup = lookup == null ? ItemLookup.empty() : lookup;
        this.service = new RecipeService(lookupCatalog, pool, this.lookup);
    }

    @Override
    public void register(ApiRegistry registry) {
        registry.register("recipe.find", new RpcMethod<CraftRequests.RecipeFind, CraftResults.RecipeFind>() {

            @Override
            public CraftRequests.RecipeFind parse(Params params) {
                ItemQueryText item = ItemQueryText.of(CraftParams.requiredNonBlank(params, "item"));
                int limit = params.optionalInt("limit", RecipeService.DEFAULT_FIND_LIMIT);
                if (limit <= 0) {
                    throw ErrorCodes.invalidParams("parameter 'limit' must be a positive integer");
                }
                String direction = params.optionalChoice("direction", "produces", "produces", "uses");
                String kind = params.has("kind") ? params.requireChoice("kind", "vanilla", "machine") : null;
                String mapId = CraftParams.optionalNonBlank(params, "mapId");
                return new CraftRequests.RecipeFind(item, direction, kind, mapId, limit);
            }

            @Override
            public CraftResults.RecipeFind invoke(CraftRequests.RecipeFind request, RpcContext ctx) {
                try {
                    return service.find(request);
                } catch (TeaException e) {
                    throw new RpcException(e.code, e.getMessage());
                }
            }

            @Override
            public JsonElement encode(CraftResults.RecipeFind result) {
                CompactStacks.Names names = new CompactStacks.Names();
                JsonArray recipes = new JsonArray();
                for (RecipeDef recipe : result.recipes) {
                    recipes.add(CraftViews.recipe(recipe, service.isFavorite(recipe.id), true, lookup, names));
                }
                JsonObject out = new JsonObject();
                out.add("recipes", recipes);
                out.addProperty("total", result.total);
                out.addProperty("limit", result.limit);
                names.addTo(out);
                return out;
            }
        });
        registry.register("recipe.get", new RpcMethod<CraftRequests.RecipeId, RecipeDef>() {

            @Override
            public CraftRequests.RecipeId parse(Params params) {
                return new CraftRequests.RecipeId(CraftParams.requiredNonBlank(params, "recipeId"));
            }

            @Override
            public RecipeDef invoke(CraftRequests.RecipeId request, RpcContext ctx) {
                try {
                    return service.get(request);
                } catch (TeaException e) {
                    throw new RpcException(e.code, e.getMessage());
                }
            }

            @Override
            public JsonElement encode(RecipeDef result) {
                CompactStacks.Names names = new CompactStacks.Names();
                JsonObject out = new JsonObject();
                out.add("recipe", CraftViews.recipe(result, service.isFavorite(result.id), true, lookup, names));
                names.addTo(out);
                return out;
            }
        });
        registry.register("recipe.pool.list", new RpcMethod<CraftRequests.Empty, CraftResults.PoolList>() {

            @Override
            public CraftRequests.Empty parse(Params params) {
                return CraftRequests.Empty.INSTANCE;
            }

            @Override
            public CraftResults.PoolList invoke(CraftRequests.Empty request, RpcContext ctx) {
                try {
                    return service.poolList();
                } catch (TeaException e) {
                    throw new RpcException(e.code, e.getMessage());
                }
            }

            @Override
            public JsonElement encode(CraftResults.PoolList result) {
                CompactStacks.Names names = new CompactStacks.Names();
                JsonArray recipes = new JsonArray();
                for (RecipeDef recipe : result.recipes) {
                    recipes.add(CraftViews.recipe(recipe, service.isFavorite(recipe.id), false, lookup, names));
                }
                JsonArray unresolved = new JsonArray();
                for (String id : result.unresolved) unresolved.add(new JsonPrimitive(id));
                JsonObject out = new JsonObject();
                out.add("recipes", recipes);
                out.add("unresolved", unresolved);
                names.addTo(out);
                return out;
            }
        });
        registry.register("recipe.pool.add", new RpcMethod<CraftRequests.RecipeId, CraftResults.PoolAdd>() {

            @Override
            public CraftRequests.RecipeId parse(Params params) {
                return new CraftRequests.RecipeId(CraftParams.requiredNonBlank(params, "recipeId"));
            }

            @Override
            public CraftResults.PoolAdd invoke(CraftRequests.RecipeId request, RpcContext ctx) {
                try {
                    return service.poolAdd(request);
                } catch (TeaException e) {
                    throw new RpcException(e.code, e.getMessage());
                }
            }

            @Override
            public JsonElement encode(CraftResults.PoolAdd result) {
                JsonObject out = new JsonObject();
                out.addProperty("recipeId", result.recipeId);
                out.addProperty("added", result.added);
                out.addProperty("favorite", true);
                return out;
            }
        });
        registry.register("recipe.pool.remove", new RpcMethod<CraftRequests.RecipeId, CraftResults.PoolRemove>() {

            @Override
            public CraftRequests.RecipeId parse(Params params) {
                return new CraftRequests.RecipeId(CraftParams.requiredNonBlank(params, "recipeId"));
            }

            @Override
            public CraftResults.PoolRemove invoke(CraftRequests.RecipeId request, RpcContext ctx) {
                try {
                    return service.poolRemove(request);
                } catch (TeaException e) {
                    throw new RpcException(e.code, e.getMessage());
                }
            }

            @Override
            public JsonElement encode(CraftResults.PoolRemove result) {
                JsonObject out = new JsonObject();
                out.addProperty("recipeId", result.recipeId);
                out.addProperty("removed", result.removed);
                return out;
            }
        });
        registry.register("recipe.pool.clear", new RpcMethod<CraftRequests.Empty, CraftResults.PoolClear>() {

            @Override
            public CraftRequests.Empty parse(Params params) {
                return CraftRequests.Empty.INSTANCE;
            }

            @Override
            public CraftResults.PoolClear invoke(CraftRequests.Empty request, RpcContext ctx) {
                try {
                    return service.poolClear();
                } catch (TeaException e) {
                    throw new RpcException(e.code, e.getMessage());
                }
            }

            @Override
            public JsonElement encode(CraftResults.PoolClear result) {
                JsonObject out = new JsonObject();
                out.addProperty("removed", result.removed);
                return out;
            }
        });
        registry.register("recipe.pool.reload", new RpcMethod<CraftRequests.Empty, CraftResults.PoolReload>() {

            @Override
            public CraftRequests.Empty parse(Params params) {
                return CraftRequests.Empty.INSTANCE;
            }

            @Override
            public CraftResults.PoolReload invoke(CraftRequests.Empty request, RpcContext ctx) {
                try {
                    return service.poolReload();
                } catch (TeaException e) {
                    throw new RpcException(e.code, e.getMessage());
                }
            }

            @Override
            public JsonElement encode(CraftResults.PoolReload result) {
                JsonArray unresolved = new JsonArray();
                for (String id : result.unresolved) unresolved.add(new JsonPrimitive(id));
                JsonObject out = new JsonObject();
                out.addProperty("count", result.count);
                out.add("unresolved", unresolved);
                return out;
            }
        });
    }
}
