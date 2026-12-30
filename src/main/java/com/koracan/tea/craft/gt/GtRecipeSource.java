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

import com.koracan.tea.craft.Ingredient;
import com.koracan.tea.craft.ItemPattern;
import com.koracan.tea.craft.McItemCodec;
import com.koracan.tea.craft.RecipeCatalog;
import com.koracan.tea.craft.RecipeDef;
import com.koracan.tea.craft.RecipeIndex;
import com.koracan.tea.model.FluidStackData;
import com.koracan.tea.model.ItemStackData;
import com.koracan.tea.model.OreDictionaryLookup;

import gregtech.api.recipe.RecipeMap;
import gregtech.api.util.GTRecipe;

/**
 * Recipe catalog sourced from live GT5u {@link RecipeMap}s. By default every registered recipe map is indexed lazily on
 * first use so machine recipes can be browsed and favorited without requiring a matching machine to be loaded. Item
 * and fluid inputs/outputs, item/fluid output chances, ore-dictionary alternatives (as ingredient options), catalysts
 * (non-consumed inputs) and durations are preserved. Hidden, fake and disabled recipes are skipped.
 */
public final class GtRecipeSource implements RecipeCatalog {

    /** Supplies recipe map ids; called on the thread using the catalog. */
    public interface MapIdSupplier {

        Collection<String> get();
    }

    private final MapIdSupplier mapIdSupplier;
    private final RecipeIndex index = new RecipeIndex();
    private final Set<String> attemptedIds = new LinkedHashSet<String>();
    private final Set<String> indexedIds = new LinkedHashSet<String>();
    private final Set<String> unresolvedIds = new LinkedHashSet<String>();
    private final Map<String, Integer> skipCounts = new LinkedHashMap<String, Integer>();

    /** Indexes every recipe map currently registered in {@link RecipeMap#ALL_RECIPE_MAPS}. */
    public GtRecipeSource() {
        this((MapIdSupplier) null);
    }

    public GtRecipeSource(final Collection<String> mapIds) {
        this(new MapIdSupplier() {

            @Override
            public Collection<String> get() {
                return mapIds;
            }
        });
    }

    public GtRecipeSource(MapIdSupplier mapIdSupplier) {
        this.mapIdSupplier = mapIdSupplier;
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
        } catch (Throwable ignored) {}
        try {
            return RecipeMap.getFromOldIdentifier(id);
        } catch (Throwable ignored) {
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
            int recipeIndex = 0;
            for (GTRecipe recipe : recipes) {
                try {
                    RecipeDef def = convert(id, recipeIndex, recipe);
                    if (def != null) index.add(def);
                } catch (Throwable t) {
                    skip("error");
                }
                recipeIndex++;
            }
        }
    }

    private RecipeDef convert(String mapId, int recipeIndex, GTRecipe recipe) {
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
                LinkedHashMap<String, ItemPattern> options = new LinkedHashMap<String, ItemPattern>();
                ItemStack[] alternatives = altSlots != null && i < altSlots.length ? altSlots[i] : null;
                String oreName = oreNameFor(oreDictIds, i);
                if (oreName == null && alternatives != null && alternatives.length > 1) {
                    List<ItemStackData> members = new ArrayList<ItemStackData>();
                    for (ItemStack alternative : alternatives) {
                        ItemStackData data = McItemCodec.fromStack(alternative, true);
                        if (data != null) members.add(data);
                    }
                    if (!members.isEmpty()) oreName = OreDictionaryLookup.current()
                        .findOreName(members);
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
                if (options.isEmpty()) addPattern(options, stack);
                if (options.isEmpty()) {
                    skip("unconvertible_input");
                    return null;
                }
                inputs.add(new Ingredient(new ArrayList<ItemPattern>(options.values()), count, consumed));
            }
        }
        List<FluidStackData> fluidInputs = convertFluids(recipe.mFluidInputs);
        if (inputs.isEmpty() && fluidInputs.isEmpty()) {
            skip("no_inputs");
            return null;
        }

        List<ItemStackData> outputs = new ArrayList<ItemStackData>();
        List<Integer> outputChances = new ArrayList<Integer>();
        if (recipe.mOutputs != null) {
            for (int i = 0; i < recipe.mOutputs.length; i++) {
                ItemStack output = recipe.mOutputs[i];
                if (output == null || output.getItem() == null || output.stackSize <= 0) continue;
                ItemStackData data = McItemCodec.fromStack(output);
                if (data != null) {
                    outputs.add(data);
                    outputChances.add(Integer.valueOf(normalizeChance(recipe.getOutputChance(i))));
                }
            }
        }
        List<FluidStackData> fluidOutputs = new ArrayList<FluidStackData>();
        List<Integer> fluidOutputChances = new ArrayList<Integer>();
        if (recipe.mFluidOutputs != null) {
            for (int i = 0; i < recipe.mFluidOutputs.length; i++) {
                FluidStackData data = convertFluid(recipe.mFluidOutputs[i]);
                if (data == null) continue;
                fluidOutputs.add(data);
                fluidOutputChances.add(Integer.valueOf(normalizeChance(recipe.getFluidOutputChance(i))));
            }
        }
        if (outputs.isEmpty() && fluidOutputs.isEmpty()) {
            skip("no_outputs");
            return null;
        }
        return new RecipeDef(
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
            recipe.mDuration);
    }

    private static int normalizeChance(int chance) {
        if (chance < 0) return 0;
        if (chance > RecipeDef.FULL_CHANCE) return RecipeDef.FULL_CHANCE;
        return chance;
    }

    private static void addPattern(Map<String, ItemPattern> options, ItemStack stack) {
        if (stack == null) return;
        ItemStackData data = McItemCodec.fromStack(stack, true);
        if (data == null) return;
        ItemPattern pattern = new ItemPattern(data.item, data.meta);
        if (!options.containsKey(pattern.key())) options.put(pattern.key(), pattern);
    }

    private static String oreNameFor(int[] oreDictIds, int index) {
        if (oreDictIds == null || index < 0 || index >= oreDictIds.length) return null;
        int id = oreDictIds[index];
        if (id < 0) return null;
        try {
            String name = OreDictionary.getOreName(id);
            if (name == null || name.isEmpty() || "Unknown".equals(name)) return null;
            return name;
        } catch (RuntimeException | LinkageError ignored) {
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
        try {
            String localized = stack.getLocalizedName();
            if (localized != null) display = localized;
        } catch (RuntimeException | LinkageError ignored) {
            // display is optional
        }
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
