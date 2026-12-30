package com.koracan.tea.craft;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import com.koracan.tea.model.ItemQuery;
import com.koracan.tea.model.ItemStackData;
import com.koracan.tea.model.OreDictionaryLookup;

/** Source of recipes for the planner. */
public interface RecipeCatalog {

    /**
     * Recipes producing an item matching the target identity. A target with meta {@code -1} matches any meta of the
     * same registry item.
     */
    List<RecipeDef> recipesFor(ItemStackData target);

    /** Recipes that consume an item matching the target as an input (NEI uses lookup). */
    default List<RecipeDef> recipesUsing(ItemStackData target) {
        if (target == null) return Collections.emptyList();
        List<RecipeDef> out = new ArrayList<RecipeDef>();
        Collection<RecipeDef> all = allRecipes();
        if (all != null) {
            for (RecipeDef recipe : all) {
                if (recipe != null && recipe.uses(target)) out.add(recipe);
            }
        }
        return Collections.unmodifiableList(out);
    }

    /** All item prototypes this catalog can produce (used to resolve item queries). */
    default Collection<ItemStackData> knownItems() {
        return Collections.emptyList();
    }

    /** All item prototypes that appear as recipe inputs (used to resolve uses queries). */
    default Collection<ItemStackData> knownInputItems() {
        Map<String, ItemStackData> known = new LinkedHashMap<String, ItemStackData>();
        Collection<RecipeDef> all = allRecipes();
        if (all != null) {
            for (RecipeDef recipe : all) {
                if (recipe == null) continue;
                for (Ingredient ingredient : recipe.inputs) {
                    if (ingredient == null) continue;
                    for (ItemPattern pattern : ingredient.options) {
                        if (pattern == null) continue;
                        if (pattern.isOre()) {
                            List<ItemStackData> members = OreDictionaryLookup.current()
                                .ores(pattern.ore);
                            if (members != null) {
                                for (ItemStackData member : members) {
                                    if (member == null || member.item == null || member.item.isEmpty()) continue;
                                    String key = member.item + "\u0000" + member.meta;
                                    if (!known.containsKey(key)) {
                                        known.put(
                                            key,
                                            new ItemStackData(member.item, member.meta, 1, member.display, null, ""));
                                    }
                                }
                            }
                            continue;
                        }
                        String key = pattern.item + "\u0000" + pattern.meta;
                        if (!known.containsKey(key)) {
                            known.put(key, new ItemStackData(pattern.item, pattern.meta, 1, "", null, ""));
                        }
                    }
                }
            }
        }
        return new ArrayList<ItemStackData>(known.values());
    }

    /**
     * Known prototypes matching a compiled recipe query. Catalogs backed by a {@link RecipeIndex} override this with
     * indexed lookup; the default filters the flat known-prototype collection.
     */
    default List<ItemStackData> matchingPrototypes(ItemQuery.Compiled query, boolean usesInputs) {
        if (query == null) return Collections.emptyList();
        Collection<ItemStackData> known = usesInputs ? knownInputItems() : knownItems();
        List<ItemStackData> out = new ArrayList<ItemStackData>();
        if (known != null) {
            for (ItemStackData proto : known) {
                if (proto == null) continue;
                ItemStackData one = proto.withCount(1);
                if (RecipeIndex.matchesPrototype(query, one, usesInputs)) out.add(one);
            }
        }
        return out;
    }

    /** Recipes whose inputs literally accept the given ore dictionary name. */
    default List<RecipeDef> recipesUsingOre(String oreName) {
        if (oreName == null || oreName.isEmpty()) return Collections.emptyList();
        LinkedHashMap<String, RecipeDef> found = new LinkedHashMap<String, RecipeDef>();
        Collection<RecipeDef> all = allRecipes();
        if (all != null) {
            for (RecipeDef recipe : all) {
                if (recipe != null && recipe.usesOre(oreName)) found.put(recipe.id, recipe);
            }
        }
        return new ArrayList<RecipeDef>(found.values());
    }

    /** Union of recipes using any of the supplied prototypes. */
    default List<RecipeDef> recipesUsingPrototypes(List<ItemStackData> targets) {
        if (targets == null || targets.isEmpty()) return Collections.emptyList();
        List<RecipeDef> out = new ArrayList<RecipeDef>();
        for (ItemStackData target : targets) {
            if (target == null) continue;
            List<RecipeDef> list = recipesUsing(target);
            if (list != null) out.addAll(list);
        }
        return out;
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
