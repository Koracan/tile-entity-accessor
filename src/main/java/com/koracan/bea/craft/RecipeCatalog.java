package com.koracan.bea.craft;

import java.util.Collection;
import java.util.Collections;
import java.util.List;

import com.koracan.bea.model.ItemStackData;

/** Source of recipes for the planner. */
public interface RecipeCatalog {

    /**
     * Recipes producing an item matching the target identity. A target with meta {@code -1} matches any meta of the
     * same registry item.
     */
    List<RecipeDef> recipesFor(ItemStackData target);

    /** All item prototypes this catalog can produce (used to resolve item queries). */
    default Collection<ItemStackData> knownItems() {
        return Collections.emptyList();
    }

    /** All recipes known to this catalog, in catalog order. */
    default Collection<RecipeDef> allRecipes() {
        return Collections.emptyList();
    }

    /** Looks up a recipe by its stable id, or returns null when unknown. */
    default RecipeDef recipeById(String id) {
        return null;
    }

    /** Recipe map ids known to this catalog (GT machine maps; empty for vanilla). */
    default List<String> knownRecipeMaps() {
        return Collections.emptyList();
    }

    /** Resolves an item query against known recipe outputs; throws AMBIGUOUS / NOT_FOUND RpcException. */
    default ItemStackData resolveItem(String query, Collection<ItemStackData> knownItems) {
        return ItemResolver.resolve(query, knownItems);
    }

    default ItemStackData resolveItem(String query) {
        return ItemResolver.resolve(query, knownItems());
    }
}
