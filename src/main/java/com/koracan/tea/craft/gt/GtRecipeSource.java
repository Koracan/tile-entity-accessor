package com.koracan.tea.craft.gt;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import net.minecraft.item.ItemStack;
import net.minecraftforge.fluids.Fluid;
import net.minecraftforge.fluids.FluidStack;
import net.minecraftforge.oredict.OreDictionary;

import com.koracan.tea.TeaMod;
import com.koracan.tea.ThrottledLog;
import com.koracan.tea.craft.Ingredient;
import com.koracan.tea.craft.ItemPattern;
import com.koracan.tea.craft.McItemCodec;
import com.koracan.tea.craft.RecipeCatalog;
import com.koracan.tea.craft.RecipeDef;
import com.koracan.tea.craft.RecipeIndex;
import com.koracan.tea.model.FluidStackData;
import com.koracan.tea.model.ItemLookup;
import com.koracan.tea.model.ItemQuery;
import com.koracan.tea.model.ItemStackData;

import gregtech.api.enums.GTValues;
import gregtech.api.recipe.RecipeMap;
import gregtech.api.util.GTRecipe;
import gregtech.api.util.GTUtility;

/**
 * Recipe catalog sourced from live GT5u {@link RecipeMap}s. By default every registered recipe map is indexed lazily on
 * first use so machine recipes can be browsed and favorited without requiring a matching machine to be loaded. Item
 * and fluid inputs/outputs, item/fluid output chances, ore-dictionary alternatives (as ingredient options), catalysts
 * (non-consumed inputs) and durations are preserved. Hidden, fake and disabled recipes are skipped.
 */
public final class GtRecipeSource implements RecipeCatalog {

    private static final java.util.concurrent.ConcurrentHashMap<String, String> FLUID_DISPLAY_CACHE = new java.util.concurrent.ConcurrentHashMap<String, String>();
    private static final ThrottledLog GT_API_WARN = new ThrottledLog();

    /** Supplies recipe map ids; called on the thread using the catalog. */
    public interface MapIdSupplier {

        Collection<String> get();
    }

    private final MapIdSupplier mapIdSupplier;
    private final ItemLookup lookup;
    private final RecipeIndex index;
    private final Set<String> attemptedIds = new LinkedHashSet<String>();
    private final Set<String> indexedIds = new LinkedHashSet<String>();
    private final Set<String> unresolvedIds = new LinkedHashSet<String>();
    private final Map<String, Integer> skipCounts = new LinkedHashMap<String, Integer>();

    /** Indexes every recipe map currently registered in {@link RecipeMap#ALL_RECIPE_MAPS}. */
    public GtRecipeSource(ItemLookup lookup) {
        this((MapIdSupplier) null, lookup);
    }

    public GtRecipeSource(final Collection<String> mapIds, ItemLookup lookup) {
        this(new MapIdSupplier() {

            @Override
            public Collection<String> get() {
                return mapIds;
            }
        }, lookup);
    }

    public GtRecipeSource(MapIdSupplier mapIdSupplier, ItemLookup lookup) {
        this.mapIdSupplier = mapIdSupplier;
        this.lookup = lookup;
        this.index = new RecipeIndex(180000, lookup);
    }

    private static List<String> allRecipeMapIds() {
        List<String> ids = new ArrayList<String>(RecipeMap.ALL_RECIPE_MAPS.keySet());
        Collections.sort(ids);
        return ids;
    }

    /** Resolves a GT recipe map id or old unique identifier to a live {@link RecipeMap}, or null. */
    public static RecipeMap<?> findRecipeMap(String id) {
        if (id == null || id.isEmpty()) return null;
        try {
            RecipeMap<?> map = RecipeMap.ALL_RECIPE_MAPS.get(id);
            if (map != null) return map;
        } catch (Throwable e) {
            GT_API_WARN.warn("GT recipe: failed to look up recipe map " + id, e);
        }
        try {
            return RecipeMap.getFromOldIdentifier(id);
        } catch (Throwable e) {
            GT_API_WARN.warn("GT recipe: failed to look up old recipe map identifier " + id, e);
            return null;
        }
    }

    /** Indexes recipes for any newly available recipe map ids. Safe to call repeatedly. */
    public synchronized void ensureIndexed() {
        Collection<String> ids = mapIdSupplier == null ? allRecipeMapIds() : mapIdSupplier.get();
        if (ids == null) return;
        for (String id : ids) {
            if (id == null || id.isEmpty() || attemptedIds.contains(id)) continue;
            attemptedIds.add(id);
            RecipeMap<?> map = findRecipeMap(id);
            if (map == null) {
                unresolvedIds.add(id);
                continue;
            }
            indexedIds.add(id);
            Collection<GTRecipe> recipes;
            try {
                recipes = map.getAllRecipes();
            } catch (Throwable t) {
                skip("error");
                continue;
            }
            if (recipes == null) continue;
            int amperage;
            try {
                amperage = map.getAmperage();
            } catch (Throwable t) {
                amperage = 1;
            }
            if (amperage < 1) amperage = 1;
            int recipeIndex = 0;
            for (GTRecipe recipe : recipes) {
                RecipeDef def;
                try {
                    def = convert(id, amperage, recipeIndex, recipe);
                } catch (Throwable t) {
                    skip("error");
                    def = null;
                }
                if (def != null) {
                    index.add(def);
                }
                recipeIndex++;
            }
        }
    }

    private RecipeDef convert(String mapId, int mapAmperage, int recipeIndex, GTRecipe recipe) {
        if (recipe == null) return null;
        if (!recipe.mEnabled || recipe.mHidden || recipe.mFakeRecipe) {
            skip("hidden_or_fake");
            return null;
        }

        GTRecipe.GTRecipe_WithAlt altRecipe = recipe instanceof GTRecipe.GTRecipe_WithAlt
            ? (GTRecipe.GTRecipe_WithAlt) recipe
            : null;
        ItemStack[][] altSlots = altRecipe == null ? null : altRecipe.mOreDictAlt;
        int[] oreDictIds = altRecipe == null ? null : altRecipe.mOreDictIds;
        List<Ingredient> inputs = new ArrayList<Ingredient>();
        if (recipe.mInputs != null) {
            for (int i = 0; i < recipe.mInputs.length; i++) {
                ItemStack stack = recipe.mInputs[i];
                if (stack == null) continue;
                if (stack.getItem() == null) {
                    skip("unconvertible_input");
                    return null;
                }
                boolean consumed = stack.stackSize > 0;
                int count = consumed ? stack.stackSize : 1;
                List<ItemPattern> options = new ArrayList<ItemPattern>();
                ItemStack[] alternatives = altSlots != null && i < altSlots.length ? altSlots[i] : null;
                String oreName = oreNameFor(oreDictIds, i);
                if (oreName == null && alternatives != null && alternatives.length > 1) {
                    List<ItemStackData> members = new ArrayList<ItemStackData>();
                    for (ItemStack alternative : alternatives) {
                        ItemStackData data = McItemCodec.identity(alternative, true);
                        if (data != null) members.add(data);
                    }
                    if (!members.isEmpty()) oreName = lookup.findOreName(members);
                }
                if (oreName != null) {
                    inputs.add(new Ingredient(ItemPattern.ore(oreName), count, consumed));
                    continue;
                }
                if (alternatives != null) {
                    for (ItemStack alternative : alternatives) {
                        addPattern(options, alternative);
                    }
                }
                if (options.isEmpty()) {
                    ItemPattern pattern = McItemCodec.patternOf(stack, true);
                    if (pattern != null) options.add(pattern);
                }
                if (options.isEmpty()) {
                    skip("unconvertible_input");
                    return null;
                }
                inputs.add(new Ingredient(options, count, consumed));
            }
        }
        List<FluidStackData> fluidInputs = convertFluids(recipe.mFluidInputs);
        if (inputs.isEmpty() && fluidInputs.isEmpty()) {
            skip("no_inputs");
            return null;
        }

        List<ItemStackData> outputs = new ArrayList<ItemStackData>();
        List<Integer> outputChances = null;
        if (recipe.mOutputs != null) {
            for (int i = 0; i < recipe.mOutputs.length; i++) {
                ItemStack output = recipe.mOutputs[i];
                if (output == null || output.getItem() == null || output.stackSize <= 0) continue;
                ItemStackData data = McItemCodec.fromStack(output);
                if (data != null) {
                    outputs.add(data);
                    int chance = normalizeChance(recipe.getOutputChance(i));
                    if (chance != RecipeDef.FULL_CHANCE || outputChances != null) {
                        if (outputChances == null) {
                            outputChances = new ArrayList<Integer>();
                            for (int j = 0; j < outputs.size() - 1; j++) {
                                outputChances.add(Integer.valueOf(RecipeDef.FULL_CHANCE));
                            }
                        }
                        outputChances.add(Integer.valueOf(chance));
                    }
                }
            }
        }
        List<FluidStackData> fluidOutputs = new ArrayList<FluidStackData>();
        List<Integer> fluidOutputChances = null;
        if (recipe.mFluidOutputs != null) {
            for (int i = 0; i < recipe.mFluidOutputs.length; i++) {
                FluidStackData data = convertFluid(recipe.mFluidOutputs[i]);
                if (data == null) continue;
                fluidOutputs.add(data);
                int chance = normalizeChance(recipe.getFluidOutputChance(i));
                if (chance != RecipeDef.FULL_CHANCE || fluidOutputChances != null) {
                    if (fluidOutputChances == null) {
                        fluidOutputChances = new ArrayList<Integer>();
                        for (int j = 0; j < fluidOutputs.size() - 1; j++) {
                            fluidOutputChances.add(Integer.valueOf(RecipeDef.FULL_CHANCE));
                        }
                    }
                    fluidOutputChances.add(Integer.valueOf(chance));
                }
            }
        }
        if (outputs.isEmpty() && fluidOutputs.isEmpty()) {
            skip("no_outputs");
            return null;
        }
        int euPerTick = Math.max(0, recipe.mEUt);
        String voltageTier = null;
        int amperage = 0;
        if (euPerTick > 0) {
            amperage = mapAmperage;
            voltageTier = voltageTierName(euPerTick, amperage);
        }
        return RecipeDef.trusted(
            "gt:" + mapId + ":" + recipeIndex,
            RecipeDef.KIND_MACHINE,
            mapId,
            inputs,
            outputs,
            Collections.<ItemStackData>emptyList(),
            fluidInputs,
            fluidOutputs,
            outputChances,
            fluidOutputChances,
            recipe.mDuration,
            voltageTier,
            euPerTick,
            amperage);
    }

    /**
     * Minimum machine voltage tier for a GT recipe. GT stores EU/t with recipe map amperage included, so divide by
     * amperage first. Like GT's NEI display, low-voltage recipes are shown as LV (ULV is not a machine tier).
     */
    private static String voltageTierName(int euPerTick, int amperage) {
        int divisor = amperage > 0 ? amperage : 1;
        long voltage = euPerTick / divisor;
        int tier = GTUtility.getTier(voltage);
        if (tier < 1) tier = 1;
        if (tier >= GTValues.VN.length) tier = GTValues.VN.length - 1;
        return GTValues.VN[tier];
    }

    private static int normalizeChance(int chance) {
        if (chance < 0) return 0;
        if (chance > RecipeDef.FULL_CHANCE) return RecipeDef.FULL_CHANCE;
        return chance;
    }

    private static void addPattern(List<ItemPattern> options, ItemStack stack) {
        ItemPattern pattern = McItemCodec.patternOf(stack, true);
        if (pattern == null) return;
        for (int i = 0; i < options.size(); i++) {
            ItemPattern existing = options.get(i);
            if (existing.meta == pattern.meta && existing.item.equals(pattern.item)) return;
        }
        options.add(pattern);
    }

    private static String oreNameFor(int[] oreDictIds, int index) {
        if (oreDictIds == null || index < 0 || index >= oreDictIds.length) return null;
        int id = oreDictIds[index];
        if (id < 0) return null;
        try {
            String name = OreDictionary.getOreName(id);
            if (name == null || name.isEmpty() || "Unknown".equals(name)) return null;
            return name;
        } catch (RuntimeException | LinkageError e) {
            GT_API_WARN.warn("GT recipe: failed to resolve ore dictionary name", e);
            return null;
        }
    }

    private static List<FluidStackData> convertFluids(FluidStack[] stacks) {
        List<FluidStackData> out = new ArrayList<FluidStackData>();
        if (stacks == null) return out;
        for (FluidStack stack : stacks) {
            FluidStackData data = convertFluid(stack);
            if (data != null) out.add(data);
        }
        return out;
    }

    private static FluidStackData convertFluid(FluidStack stack) {
        if (stack == null || stack.amount <= 0) return null;
        Fluid fluid;
        try {
            fluid = stack.getFluid();
        } catch (RuntimeException e) {
            return null;
        }
        if (fluid == null) return null;
        String name;
        try {
            name = fluid.getName();
        } catch (RuntimeException e) {
            return null;
        }
        if (name == null || name.isEmpty()) return null;
        String display = "";
        String cachedDisplay = FLUID_DISPLAY_CACHE.get(name);
        if (cachedDisplay != null) {
            return new FluidStackData(name, stack.amount, cachedDisplay);
        }
        try {
            String localized = stack.getLocalizedName();
            if (localized != null) display = localized;
        } catch (RuntimeException | LinkageError e) {
            TeaMod.LOG.debug("GT recipe: failed to read localized fluid name of " + name, e);
        }
        FLUID_DISPLAY_CACHE.putIfAbsent(name, display);
        return new FluidStackData(name, stack.amount, display);
    }

    private void skip(String reason) {
        Integer count = skipCounts.get(reason);
        skipCounts.put(reason, count == null ? 1 : count + 1);
    }

    @Override
    public List<RecipeDef> recipesFor(ItemStackData target) {
        ensureIndexed();
        return index.recipesFor(target);
    }

    @Override
    public List<RecipeDef> recipesUsing(ItemStackData target) {
        ensureIndexed();
        return index.recipesUsing(target);
    }

    @Override
    public List<RecipeDef> recipesUsingOre(String oreName) {
        ensureIndexed();
        return index.recipesUsingOre(oreName);
    }

    @Override
    public List<RecipeDef> recipesUsingPrototypes(List<ItemStackData> targets) {
        ensureIndexed();
        return index.findRecipesUsingPrototypes(targets);
    }

    @Override
    public Collection<ItemStackData> knownItems() {
        ensureIndexed();
        return index.knownItems();
    }

    @Override
    public Collection<ItemStackData> knownInputItems() {
        ensureIndexed();
        return index.knownInputItems();
    }

    @Override
    public List<ItemStackData> matchingPrototypes(ItemQuery.Compiled query, boolean usesInputs) {
        ensureIndexed();
        return index.findMatchingPrototypes(query, usesInputs);
    }

    @Override
    public Collection<RecipeDef> allRecipes() {
        ensureIndexed();
        return index.allRecipes();
    }

    @Override
    public RecipeDef recipeById(String id) {
        ensureIndexed();
        return index.recipeById(id);
    }

    @Override
    public List<String> knownRecipeMaps() {
        ensureIndexed();
        return Collections.unmodifiableList(new ArrayList<String>(indexedIds));
    }

    /** Map ids that could not be resolved to a GT RecipeMap. */
    public synchronized List<String> unresolvedMapIds() {
        return new ArrayList<String>(unresolvedIds);
    }

    /** Counts of skipped recipe conversion categories, for diagnostics. */
    public synchronized Map<String, Integer> skipCounts() {
        return new LinkedHashMap<String, Integer>(skipCounts);
    }
}
