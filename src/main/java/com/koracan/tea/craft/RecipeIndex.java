package com.koracan.tea.craft;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import com.koracan.tea.model.ItemStackData;
import com.koracan.tea.model.OreDictionaryLookup;

/** Indexes recipe definitions by output/input item and ore dictionary with cached per-target lookups. */
public final class RecipeIndex {

    private final Map<String, List<RecipeDef>> byItem = new LinkedHashMap<String, List<RecipeDef>>();
    private final Map<String, List<RecipeDef>> byInputItem = new LinkedHashMap<String, List<RecipeDef>>();
    private final Map<String, List<RecipeDef>> byInputOre = new LinkedHashMap<String, List<RecipeDef>>();
    private final Map<String, RecipeDef> byId = new LinkedHashMap<String, RecipeDef>();
    private final Map<String, Integer> order = new HashMap<String, Integer>();
    private final Set<String> expandedOreInputs = new HashSet<String>();
    private final Map<String, ItemStackData> known = new LinkedHashMap<String, ItemStackData>();
    private final Map<String, ItemStackData> knownInputs = new LinkedHashMap<String, ItemStackData>();
    private final Map<String, List<RecipeDef>> queryCache = new HashMap<String, List<RecipeDef>>();
    private final Map<String, List<RecipeDef>> usesCache = new HashMap<String, List<RecipeDef>>();

    public void add(RecipeDef recipe) {
        if (recipe == null) return;
        if (byId.containsKey(recipe.id)) return;
        byId.put(recipe.id, recipe);
        order.put(recipe.id, Integer.valueOf(order.size()));
        Set<String> itemNames = new HashSet<String>();
        for (ItemStackData out : recipe.outputs) {
            if (out == null || out.count <= 0) continue;
            itemNames.add(out.item);
            String key = StockSnapshot.keyOf(out);
            if (!known.containsKey(key)) known.put(key, out.withCount(out.count));
        }
        for (String item : itemNames) {
            List<RecipeDef> list = byItem.get(item);
            if (list == null) {
                list = new ArrayList<RecipeDef>();
                byItem.put(item, list);
            }
            list.add(recipe);
        }
        Set<String> inputNames = new HashSet<String>();
        Set<String> inputOres = new HashSet<String>();
        for (Ingredient ingredient : recipe.inputs) {
            if (ingredient == null) continue;
            for (ItemPattern pattern : ingredient.options) {
                if (pattern == null) continue;
                if (pattern.isOre()) {
                    inputOres.add(pattern.ore);
                    if (expandedOreInputs.add(pattern.ore)) addKnownOreMembers(pattern.ore);
                    continue;
                }
                inputNames.add(pattern.item);
                String key = pattern.item + "\u0000" + pattern.meta;
                if (!knownInputs.containsKey(key)) {
                    knownInputs.put(key, new ItemStackData(pattern.item, pattern.meta, 1, "", null, ""));
                }
            }
        }
        for (String item : inputNames) {
            List<RecipeDef> list = byInputItem.get(item);
            if (list == null) {
                list = new ArrayList<RecipeDef>();
                byInputItem.put(item, list);
            }
            list.add(recipe);
        }
        for (String oreName : inputOres) {
            List<RecipeDef> list = byInputOre.get(oreName);
            if (list == null) {
                list = new ArrayList<RecipeDef>();
                byInputOre.put(oreName, list);
            }
            list.add(recipe);
        }
    }

    private void addKnownOreMembers(String oreName) {
        List<ItemStackData> members = OreDictionaryLookup.current()
            .ores(oreName);
        if (members == null) return;
        for (ItemStackData member : members) {
            if (member == null || member.item == null || member.item.isEmpty()) continue;
            String key = member.item + "\u0000" + member.meta;
            if (!knownInputs.containsKey(key)) {
                knownInputs.put(key, new ItemStackData(member.item, member.meta, 1, member.display, null, ""));
            }
        }
    }

    public List<RecipeDef> recipesFor(ItemStackData target) {
        if (target == null) return Collections.emptyList();
        String cacheKey = target.item + "|" + target.meta + "|" + target.nbtDigest;
        List<RecipeDef> cached = queryCache.get(cacheKey);
        if (cached != null) return cached;
        List<RecipeDef> result = new ArrayList<RecipeDef>();
        List<RecipeDef> candidates = byItem.get(target.item);
        if (candidates != null) {
            for (RecipeDef recipe : candidates) {
                if (producesMatching(recipe, target)) result.add(recipe);
            }
        }
        List<RecipeDef> frozen = Collections.unmodifiableList(result);
        queryCache.put(cacheKey, frozen);
        return frozen;
    }

    private static boolean producesMatching(RecipeDef recipe, ItemStackData target) {
        for (ItemStackData out : recipe.outputs) {
            if (out == null) continue;
            if (!out.item.equals(target.item)) continue;
            if (target.meta != ItemPattern.WILDCARD_META && out.meta != ItemPattern.WILDCARD_META
                && out.meta != target.meta) continue;
            if (!target.nbtDigest.isEmpty() && !out.nbtDigest.isEmpty() && !target.nbtDigest.equals(out.nbtDigest))
                continue;
            if (!target.nbtDigest.isEmpty() && out.nbtDigest.isEmpty()) continue;
            return true;
        }
        return false;
    }

    public Collection<ItemStackData> knownItems() {
        return new ArrayList<ItemStackData>(known.values());
    }

    public Collection<ItemStackData> knownInputItems() {
        return new ArrayList<ItemStackData>(knownInputs.values());
    }

    public List<RecipeDef> recipesUsing(ItemStackData target) {
        if (target == null) return Collections.emptyList();
        String cacheKey = target.item + "|" + target.meta;
        List<RecipeDef> cached = usesCache.get(cacheKey);
        if (cached != null) return cached;
        LinkedHashMap<String, RecipeDef> found = new LinkedHashMap<String, RecipeDef>();
        List<RecipeDef> candidates = byInputItem.get(target.item);
        if (candidates != null) {
            for (RecipeDef recipe : candidates) {
                if (recipe.uses(target)) found.put(recipe.id, recipe);
            }
        }
        OreDictionaryLookup lookup = OreDictionaryLookup.current();
        List<String> targetOres = target.meta == ItemPattern.WILDCARD_META ? null
            : lookup.oreNames(target.item, target.meta);
        if (targetOres != null) {
            for (String oreName : targetOres) {
                List<RecipeDef> oreCandidates = byInputOre.get(oreName);
                if (oreCandidates == null) continue;
                for (RecipeDef recipe : oreCandidates) {
                    if (recipe.uses(target)) found.put(recipe.id, recipe);
                }
            }
        }
        if (target.meta == ItemPattern.WILDCARD_META) {
            for (List<RecipeDef> oreCandidates : byInputOre.values()) {
                for (RecipeDef recipe : oreCandidates) {
                    if (recipe.uses(target)) found.put(recipe.id, recipe);
                }
            }
        }
        List<RecipeDef> result = new ArrayList<RecipeDef>(found.values());
        Collections.sort(result, new Comparator<RecipeDef>() {

            @Override
            public int compare(RecipeDef a, RecipeDef b) {
                Integer oa = order.get(a.id);
                Integer ob = order.get(b.id);
                return Integer.compare(
                    oa == null ? Integer.MAX_VALUE : oa.intValue(),
                    ob == null ? Integer.MAX_VALUE : ob.intValue());
            }
        });
        List<RecipeDef> frozen = Collections.unmodifiableList(result);
        usesCache.put(cacheKey, frozen);
        return frozen;
    }

    public List<RecipeDef> recipesUsingOre(String oreName) {
        if (oreName == null || oreName.isEmpty()) return Collections.emptyList();
        List<RecipeDef> direct = byInputOre.get(oreName);
        if (direct == null) {
            for (Map.Entry<String, List<RecipeDef>> entry : byInputOre.entrySet()) {
                if (entry.getKey() != null && entry.getKey()
                    .equalsIgnoreCase(oreName)) {
                    direct = entry.getValue();
                    break;
                }
            }
        }
        if (direct == null) return Collections.emptyList();
        return Collections.unmodifiableList(new ArrayList<RecipeDef>(direct));
    }

    public Collection<RecipeDef> allRecipes() {
        return new ArrayList<RecipeDef>(byId.values());
    }

    public RecipeDef recipeById(String id) {
        return id == null ? null : byId.get(id);
    }

    public int recipeCount() {
        return queryCache.size();
    }
}
