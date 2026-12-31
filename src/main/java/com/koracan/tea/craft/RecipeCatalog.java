package com.koracan.tea.craft;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import com.koracan.tea.model.ItemLookup;
import com.koracan.tea.model.ItemQuery;
import com.koracan.tea.model.ItemQueryText;
import com.koracan.tea.model.ItemStackData;

public interface RecipeCatalog {

    List<RecipeDef> recipesFor(ItemStackData target);

    default List<RecipeDef> recipesUsing(ItemStackData target) {
        if (target == null) return Collections.emptyList();
        List<RecipeDef> out = new ArrayList<RecipeDef>();
        Collection<RecipeDef> all = allRecipes();
        if (all != null) {
            for (RecipeDef recipe : all) {
                if (recipe != null && recipe.uses(target, ItemLookup.empty())) out.add(recipe);
            }
        }
        return Collections.unmodifiableList(out);
    }

    default Collection<ItemStackData> knownItems() {
        return Collections.emptyList();
    }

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
                            continue;
                        }
                        String key = pattern.item.registryName() + "\u0000" + pattern.meta;
                        if (!known.containsKey(key)) {
                            known.put(key, new ItemStackData(pattern.item, pattern.meta, 1, "", null, ""));
                        }
                    }
                }
            }
        }
        return new ArrayList<ItemStackData>(known.values());
    }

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

    default Collection<RecipeDef> allRecipes() {
        return Collections.emptyList();
    }

    default RecipeDef recipeById(String id) {
        return null;
    }

    default List<String> knownRecipeMaps() {
        return Collections.emptyList();
    }

    default ItemStackData resolveItem(String query, Collection<ItemStackData> knownItems, ItemLookup lookup) {
        return lookup.resolveKnownItem(query, knownItems);
    }

    default ItemStackData resolveItem(ItemQueryText query, Collection<ItemStackData> knownItems, ItemLookup lookup) {
        return lookup.resolveKnownItem(query, knownItems);
    }

    default ItemStackData resolveItem(String query, ItemLookup lookup) {
        return lookup.resolveKnownItem(query, knownItems());
    }

    default ItemStackData resolveItem(ItemQueryText query, ItemLookup lookup) {
        return lookup.resolveKnownItem(query, knownItems());
    }
}
