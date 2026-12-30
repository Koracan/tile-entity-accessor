package com.koracan.tea.craft;

import java.util.ArrayList;
import java.util.BitSet;
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

import com.koracan.tea.model.ItemNameIndex;
import com.koracan.tea.model.ItemQuery;
import com.koracan.tea.model.ItemStackData;
import com.koracan.tea.model.OreDictionaryLookup;

/** Indexes recipe definitions by output/input item and ore dictionary with cached per-target lookups. */
public final class RecipeIndex {

    private final Map<String, List<RecipeDef>> byItem;
    private final Map<String, List<RecipeDef>> byItemMeta;
    private final Map<String, List<RecipeDef>> byItemWildcardMeta;
    private final Map<String, List<RecipeDef>> byInputItem;
    private final Map<String, List<RecipeDef>> byInputItemMeta;
    private final Map<String, List<RecipeDef>> byInputWildcardMeta;
    private final Map<String, List<RecipeDef>> byInputOre;
    private final Map<String, RecipeDef> byId;
    private final List<RecipeDef> ordered;
    private final Map<RecipeDef, Integer> recipeOrder;
    private final Set<String> expandedOreInputs;
    private final Map<String, ItemStackData> known;
    private final Map<String, ItemStackData> knownInputs;
    private final Map<String, List<RecipeDef>> queryCache = new HashMap<String, List<RecipeDef>>();
    private final Map<String, List<RecipeDef>> usesCache = new HashMap<String, List<RecipeDef>>();
    private QueryIndex outputIndex;
    private QueryIndex inputIndex;
    private final List<String> outputNameScratch = new ArrayList<String>();
    private final List<String> outputMetaScratch = new ArrayList<String>();
    private final List<String> outputWildcardScratch = new ArrayList<String>();
    private final List<String> inputNameScratch = new ArrayList<String>();
    private final List<String> inputMetaScratch = new ArrayList<String>();
    private final List<String> inputWildcardScratch = new ArrayList<String>();
    private final List<String> inputOreScratch = new ArrayList<String>();

    public RecipeIndex() {
        this(256);
    }

    public RecipeIndex(int expectedRecipes) {
        int cap = Math.max(16, expectedRecipes);
        int itemCap = Math.max(16, Math.min(4096, cap));
        int metaCap = Math.max(16, Math.min(65536, cap / 2));
        byItem = new LinkedHashMap<String, List<RecipeDef>>(itemCap);
        byItemMeta = new LinkedHashMap<String, List<RecipeDef>>(metaCap);
        byItemWildcardMeta = new LinkedHashMap<String, List<RecipeDef>>(Math.max(16, itemCap / 8));
        byInputItem = new LinkedHashMap<String, List<RecipeDef>>(itemCap);
        byInputItemMeta = new LinkedHashMap<String, List<RecipeDef>>(metaCap);
        byInputWildcardMeta = new LinkedHashMap<String, List<RecipeDef>>(Math.max(16, itemCap / 8));
        byInputOre = new LinkedHashMap<String, List<RecipeDef>>(itemCap);
        byId = new LinkedHashMap<String, RecipeDef>(cap);
        ordered = new ArrayList<RecipeDef>(cap);
        recipeOrder = new IdentityHashMap<RecipeDef, Integer>(cap);
        expandedOreInputs = new HashSet<String>(itemCap);
        known = new LinkedHashMap<String, ItemStackData>(Math.max(16, cap / 3));
        knownInputs = new LinkedHashMap<String, ItemStackData>(Math.max(16, cap / 3));
    }

    public void add(RecipeDef recipe) {
        if (recipe == null) return;
        if (byId.containsKey(recipe.id)) return;
        byId.put(recipe.id, recipe);
        ordered.add(recipe);
        Integer ord = Integer.valueOf(ordered.size() - 1);
        recipeOrder.put(recipe, ord);
        List<String> itemNames = outputNameScratch;
        itemNames.clear();
        List<String> itemMetaKeys = outputMetaScratch;
        itemMetaKeys.clear();
        List<String> outputWildcardItems = outputWildcardScratch;
        outputWildcardItems.clear();
        for (ItemStackData out : recipe.outputs) {
            if (out == null || out.count <= 0) continue;
            addUnique(itemNames, out.item);
            addUnique(itemMetaKeys, out.item + '\0' + out.meta);
            if (out.meta == ItemPattern.WILDCARD_META) addUnique(outputWildcardItems, out.item);
            String key = StockSnapshot.keyOf(out);
            if (known.get(key) == null) known.put(key, out);
        }
        for (String item : itemNames) {
            List<RecipeDef> list = byItem.get(item);
            if (list == null) {
                list = new ArrayList<RecipeDef>();
                byItem.put(item, list);
            }
            list.add(recipe);
        }
        for (String metaKey : itemMetaKeys) {
            List<RecipeDef> list = byItemMeta.get(metaKey);
            if (list == null) {
                list = new ArrayList<RecipeDef>();
                byItemMeta.put(metaKey, list);
            }
            list.add(recipe);
        }
        for (String item : outputWildcardItems) {
            List<RecipeDef> wild = byItemWildcardMeta.get(item);
            if (wild == null) {
                wild = new ArrayList<RecipeDef>();
                byItemWildcardMeta.put(item, wild);
            }
            wild.add(recipe);
        }
        List<String> inputNames = inputNameScratch;
        inputNames.clear();
        List<String> inputMetaKeys = inputMetaScratch;
        inputMetaKeys.clear();
        List<String> inputWildcardItems = inputWildcardScratch;
        inputWildcardItems.clear();
        List<String> inputOres = inputOreScratch;
        inputOres.clear();
        for (Ingredient ingredient : recipe.inputs) {
            if (ingredient == null) continue;
            for (ItemPattern pattern : ingredient.options) {
                if (pattern == null) continue;
                if (pattern.isOre()) {
                    addUnique(inputOres, pattern.ore);
                    if (expandedOreInputs.add(pattern.ore)) addKnownOreMembers(pattern.ore);
                    continue;
                }
                addUnique(inputNames, pattern.item);
                String key = pattern.item + '\0' + pattern.meta;
                addUnique(inputMetaKeys, key);
                if (pattern.meta == ItemPattern.WILDCARD_META) addUnique(inputWildcardItems, pattern.item);
                if (knownInputs.get(key) == null) {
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
        for (String metaKey : inputMetaKeys) {
            List<RecipeDef> list = byInputItemMeta.get(metaKey);
            if (list == null) {
                list = new ArrayList<RecipeDef>();
                byInputItemMeta.put(metaKey, list);
            }
            list.add(recipe);
        }
        for (String item : inputWildcardItems) {
            List<RecipeDef> list = byInputWildcardMeta.get(item);
            if (list == null) {
                list = new ArrayList<RecipeDef>();
                byInputWildcardMeta.put(item, list);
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

    private static void addUnique(List<String> list, String value) {
        for (int i = 0; i < list.size(); i++) {
            if (list.get(i)
                .equals(value)) return;
        }
        list.add(value);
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
        if (target.meta == ItemPattern.WILDCARD_META) {
            List<RecipeDef> candidates = byItem.get(target.item);
            if (candidates != null) {
                for (RecipeDef recipe : candidates) {
                    if (producesMatching(recipe, target)) result.add(recipe);
                }
            }
        } else {
            List<RecipeDef> exact = byItemMeta.get(target.item + '\0' + target.meta);
            List<RecipeDef> wild = byItemWildcardMeta.get(target.item);
            if (wild == null || wild.isEmpty()) {
                if (exact != null) {
                    for (RecipeDef recipe : exact) {
                        if (producesMatching(recipe, target)) result.add(recipe);
                    }
                }
            } else {
                LinkedHashMap<String, RecipeDef> merged = new LinkedHashMap<String, RecipeDef>();
                if (exact != null) {
                    for (RecipeDef recipe : exact) {
                        if (producesMatching(recipe, target)) merged.put(recipe.id, recipe);
                    }
                }
                for (RecipeDef recipe : wild) {
                    if (producesMatching(recipe, target)) merged.put(recipe.id, recipe);
                }
                List<RecipeDef> orderedMerge = new ArrayList<RecipeDef>(merged.values());
                Collections.sort(orderedMerge, new Comparator<RecipeDef>() {

                    @Override
                    public int compare(RecipeDef a, RecipeDef b) {
                        Integer oa = recipeOrder.get(a);
                        Integer ob = recipeOrder.get(b);
                        return Integer.compare(
                            oa == null ? Integer.MAX_VALUE : oa.intValue(),
                            ob == null ? Integer.MAX_VALUE : ob.intValue());
                    }
                });
                result.addAll(orderedMerge);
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

    /**
     * True when a prototype matches the recipe query. For output queries a wildcard-meta prototype also matches
     * {@code item@meta}; for input queries an explicit meta selects only that input meta (wildcard input patterns are
     * matched per recipe through the input meta indexes).
     */
    public static boolean matchesPrototype(ItemQuery.Compiled query, ItemStackData proto, boolean usesInputs) {
        if (query == null || proto == null) return false;
        if (query.matches(proto)) return true;
        if (usesInputs && query.hasExactMeta()) return false;
        if (proto.meta != ItemPattern.WILDCARD_META) return false;
        String q = query.lowerQuery();
        String item = proto.item.toLowerCase(Locale.ROOT);
        return q.equals(item) || q.startsWith(item + "@");
    }

    /**
     * Prototypes whose recipe query matches, resolved through item/display/ore indexes instead of scanning every
     * known prototype. Results keep the known-map insertion order.
     */
    public List<ItemStackData> findMatchingPrototypes(ItemQuery.Compiled query, boolean inputs) {
        if (query == null) return Collections.emptyList();
        QueryIndex index = ensureQueryIndex(inputs);
        if (query.isMatchAll()) {
            List<ItemStackData> all = new ArrayList<ItemStackData>(index.prototypes.size());
            for (ItemStackData proto : index.prototypes) {
                if (proto != null) all.add(proto.withCount(1));
            }
            return all;
        }
        int size = index.prototypes.size();
        BitSet candidates = new BitSet(size);
        addCandidates(candidates, index.byItemName.get(query.itemNameQuery()));
        String lower = query.lowerQuery();
        String[] displays = index.lowerDisplays;
        for (int i = 0; i < size; i++) {
            String display = displays[i];
            if (!display.isEmpty() && display.contains(lower)) candidates.set(i);
        }
        List<ItemNameIndex.Entry> chinese = query.matchingChineseDisplayEntries();
        for (ItemNameIndex.Entry entry : chinese) {
            String key = entry.item.toLowerCase(Locale.ROOT) + "\u0000" + entry.meta;
            addCandidates(candidates, index.byItemMetaKey.get(key));
        }
        if (query.canonicalOre() != null) {
            for (ItemStackData member : query.oreMembers()) {
                if (member == null || member.item == null || member.item.isEmpty()) continue;
                addCandidates(candidates, index.byItemName.get(member.item.toLowerCase(Locale.ROOT)));
            }
        }
        List<ItemStackData> out = new ArrayList<ItemStackData>();
        for (int i = candidates.nextSetBit(0); i >= 0; i = candidates.nextSetBit(i + 1)) {
            ItemStackData proto = index.prototypes.get(i);
            if (proto == null) continue;
            ItemStackData one = proto.withCount(1);
            if (matchesPrototype(query, one, inputs)) out.add(one);
        }
        return out;
    }

    private static void addCandidates(BitSet candidates, List<Integer> indices) {
        if (indices == null) return;
        for (int i = 0; i < indices.size(); i++) {
            candidates.set(
                indices.get(i)
                    .intValue());
        }
    }

    private QueryIndex ensureQueryIndex(boolean inputs) {
        if (inputs) {
            if (inputIndex == null) inputIndex = new QueryIndex(knownInputs.values());
            return inputIndex;
        }
        if (outputIndex == null) outputIndex = new QueryIndex(known.values());
        return outputIndex;
    }

    private static final class QueryIndex {

        final List<ItemStackData> prototypes;
        final String[] lowerDisplays;
        final Map<String, List<Integer>> byItemName = new HashMap<String, List<Integer>>();
        final Map<String, List<Integer>> byItemMetaKey = new HashMap<String, List<Integer>>();

        QueryIndex(Collection<ItemStackData> values) {
            prototypes = new ArrayList<ItemStackData>(values);
            int size = prototypes.size();
            lowerDisplays = new String[size];
            for (int i = 0; i < size; i++) {
                ItemStackData proto = prototypes.get(i);
                if (proto == null) {
                    lowerDisplays[i] = "";
                    continue;
                }
                String item = proto.item == null ? "" : proto.item;
                String lowerItem = item.toLowerCase(Locale.ROOT);
                String display = proto.display == null ? "" : proto.display;
                lowerDisplays[i] = display.isEmpty() ? "" : display.toLowerCase(Locale.ROOT);
                addIndex(byItemName, lowerItem, i);
                addIndex(byItemMetaKey, lowerItem + "\u0000" + proto.meta, i);
            }
        }

        private static void addIndex(Map<String, List<Integer>> map, String key, int index) {
            List<Integer> list = map.get(key);
            if (list == null) {
                list = new ArrayList<Integer>();
                map.put(key, list);
            }
            list.add(Integer.valueOf(index));
        }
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
                Integer oa = recipeOrder.get(a);
                Integer ob = recipeOrder.get(b);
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

    /**
     * Union of recipes using any of the prototypes, resolved from the input/ore indexes in recipe insertion order.
     */
    public List<RecipeDef> findRecipesUsingPrototypes(List<ItemStackData> targets) {
        if (targets == null || targets.isEmpty()) return Collections.emptyList();
        BitSet used = new BitSet(ordered.size());
        OreDictionaryLookup lookup = OreDictionaryLookup.current();
        Set<String> seenOres = new HashSet<String>();
        Set<String> seenItems = new HashSet<String>();
        for (ItemStackData target : targets) {
            if (target == null) continue;
            if (target.meta == ItemPattern.WILDCARD_META) {
                if (seenItems.add(target.item)) {
                    List<RecipeDef> direct = byInputItem.get(target.item);
                    if (direct != null) {
                        for (RecipeDef recipe : direct) {
                            Integer ord = recipeOrder.get(recipe);
                            if (ord != null) used.set(ord.intValue());
                        }
                    }
                }
            } else {
                List<RecipeDef> exact = byInputItemMeta.get(target.item + '\0' + target.meta);
                if (exact != null) {
                    for (RecipeDef recipe : exact) {
                        Integer ord = recipeOrder.get(recipe);
                        if (ord != null) used.set(ord.intValue());
                    }
                }
                List<RecipeDef> wild = byInputWildcardMeta.get(target.item);
                if (wild != null) {
                    for (RecipeDef recipe : wild) {
                        Integer ord = recipeOrder.get(recipe);
                        if (ord != null) used.set(ord.intValue());
                    }
                }
            }
            List<String> ores = lookup
                .oreNames(target.item, target.meta == ItemPattern.WILDCARD_META ? -1 : target.meta);
            if (ores != null) {
                for (String ore : ores) {
                    if (!seenOres.add(ore)) continue;
                    List<RecipeDef> list = byInputOre.get(ore);
                    if (list == null) continue;
                    for (RecipeDef recipe : list) {
                        Integer ord = recipeOrder.get(recipe);
                        if (ord != null) used.set(ord.intValue());
                    }
                }
            }
        }
        List<RecipeDef> out = new ArrayList<RecipeDef>();
        for (int i = used.nextSetBit(0); i >= 0; i = used.nextSetBit(i + 1)) {
            out.add(ordered.get(i));
        }
        return out;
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
