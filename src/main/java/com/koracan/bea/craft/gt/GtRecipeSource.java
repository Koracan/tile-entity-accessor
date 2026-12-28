package com.koracan.bea.craft.gt;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import net.minecraft.item.ItemStack;
import net.minecraftforge.fluids.FluidStack;

import com.koracan.bea.craft.Ingredient;
import com.koracan.bea.craft.ItemPattern;
import com.koracan.bea.craft.McItemCodec;
import com.koracan.bea.craft.RecipeCatalog;
import com.koracan.bea.craft.RecipeDef;
import com.koracan.bea.craft.RecipeIndex;
import com.koracan.bea.model.ContainerAccess;
import com.koracan.bea.model.ContainerRef;
import com.koracan.bea.model.ItemStackData;
import com.koracan.bea.model.WorldGateway;

import gregtech.api.recipe.RecipeMap;
import gregtech.api.recipe.RecipeMaps;
import gregtech.api.util.GTRecipe;

/**
 * Recipe catalog sourced from GT5u {@link RecipeMap}s of machines that currently exist in the world.
 *
 * <p>
 * Supported: item inputs/outputs, meta 32767 wildcard inputs, ore dictionary items already resolved by GT
 * recipes, recipe duration. Skipped: hidden/fake/disabled recipes, any recipe with fluid inputs (including alt fluid
 * inputs), recipes using non-consumed (stackSize &lt;= 0) catalyst/mold inputs, recipes with no item inputs or no
 * guaranteed item outputs, and probabilistic outputs (output chance &lt; 10000; ignored rather than waited for). Fluid
 * outputs are ignored.
 *
 * <p>
 * Maps are resolved lazily on first lookup and cached. Map ids may be a GT unlocalized recipe map name
 * (e.g. gt.recipe.macerator), an old mUniqueIdentifier, or a RecipeMaps static field name.
 */
public final class GtRecipeSource implements RecipeCatalog {

    /** Supplies the recipe map ids of loaded machines; called lazily on the tick thread. */
    public interface MapIdSupplier {

        Collection<String> get();
    }

    private static volatile Map<String, RecipeMap<?>> fieldMaps;

    private final MapIdSupplier mapIdSupplier;
    private final RecipeIndex index = new RecipeIndex();
    private final Set<String> attemptedIds = new LinkedHashSet<String>();
    private final Set<String> indexedIds = new LinkedHashSet<String>();
    private final Set<String> unresolvedIds = new LinkedHashSet<String>();
    private final Map<String, Integer> skipCounts = new LinkedHashMap<String, Integer>();

    public GtRecipeSource(MapIdSupplier mapIdSupplier) {
        this.mapIdSupplier = mapIdSupplier;
    }

    public GtRecipeSource(final Collection<String> staticMapIds) {
        this(new MapIdSupplier() {

            @Override
            public Collection<String> get() {
                return staticMapIds;
            }
        });
    }

    /** Creates a source whose map ids are collected from the machines currently loaded in the world. */
    public static GtRecipeSource forGateway(final WorldGateway gateway) {
        return new GtRecipeSource(new MapIdSupplier() {

            @Override
            public Collection<String> get() {
                return loadedRecipeMapIds(gateway);
            }
        });
    }

    /** Collects distinct recipe map ids from all loaded machines (in listing order). */
    public static List<String> loadedRecipeMapIds(WorldGateway gateway) {
        LinkedHashSet<String> ids = new LinkedHashSet<String>();
        if (gateway != null) {
            List<ContainerRef> loaded = gateway.listLoaded();
            if (loaded != null) {
                for (ContainerRef ref : loaded) {
                    if (ref == null || !ref.isMachine()) continue;
                    Optional<ContainerAccess> access = gateway.openIfPresent(ref.handle);
                    if (!access.isPresent()) continue;
                    List<String> mapIds = access.get()
                        .recipeMapIds();
                    if (mapIds == null) continue;
                    for (String id : mapIds) {
                        if (id != null && !id.isEmpty()) ids.add(id);
                    }
                }
            }
        }
        return new ArrayList<String>(ids);
    }

    /** Resolves a GT recipe map id or old unique identifier to a live {@link RecipeMap}, or null. */
    public static RecipeMap<?> findRecipeMap(String id) {
        if (id == null || id.isEmpty()) return null;
        try {
            RecipeMap<?> map = RecipeMap.getFromOldIdentifier(id);
            if (map != null) return map;
        } catch (Throwable ignored) {}
        try {
            RecipeMap<?> map = RecipeMap.ALL_RECIPE_MAPS.get(id);
            if (map != null) return map;
        } catch (Throwable ignored) {}
        String simple = id;
        int dot = simple.lastIndexOf('.');
        if (dot >= 0) simple = simple.substring(dot + 1);
        Map<String, RecipeMap<?>> fields = fieldMaps();
        RecipeMap<?> map = fields.get(simple);
        if (map != null) return map;
        map = fields.get(simple.toLowerCase(Locale.ROOT));
        if (map != null) return map;
        // Old mUniqueIdentifier form: <id>_<int>_<int>_<int>_<int>_<int>
        int suffix = simple.lastIndexOf('_');
        if (suffix > 0) {
            String base = simple.substring(0, suffix);
            int us = base.lastIndexOf('_');
            if (us > 0) {
                String candidate = base.substring(0, us);
                map = fields.get(candidate);
                if (map == null) map = fields.get(candidate.toLowerCase(Locale.ROOT));
                if (map != null) return map;
            }
        }
        return null;
    }

    private static Map<String, RecipeMap<?>> fieldMaps() {
        Map<String, RecipeMap<?>> cached = fieldMaps;
        if (cached != null) return cached;
        synchronized (GtRecipeSource.class) {
            if (fieldMaps != null) return fieldMaps;
            Map<String, RecipeMap<?>> map = new HashMap<String, RecipeMap<?>>();
            try {
                for (Field field : RecipeMaps.class.getFields()) {
                    if (!RecipeMap.class.isAssignableFrom(field.getType())) continue;
                    try {
                        Object value = field.get(null);
                        if (value instanceof RecipeMap) {
                            map.put(field.getName(), (RecipeMap<?>) value);
                            map.put(
                                field.getName()
                                    .toLowerCase(Locale.ROOT),
                                (RecipeMap<?>) value);
                        }
                    } catch (Throwable ignored) {}
                }
            } catch (Throwable ignored) {}
            fieldMaps = map;
            return map;
        }
    }

    /** Indexes recipes for any newly available recipe map ids. Safe to call repeatedly. */
    public synchronized void ensureIndexed() {
        if (mapIdSupplier == null) return;
        Collection<String> ids = mapIdSupplier.get();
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
        if (hasFluidInputs(recipe)) {
            skip("fluid_inputs");
            return null;
        }
        List<Ingredient> inputs = new ArrayList<Ingredient>();
        if (recipe.mInputs != null) {
            for (ItemStack stack : recipe.mInputs) {
                if (stack == null) continue;
                if (stack.getItem() == null || stack.stackSize <= 0) {
                    skip("non_consumed_input");
                    return null;
                }
                ItemStackData data = McItemCodec.fromStack(stack, true);
                if (data == null) {
                    skip("unconvertible_input");
                    return null;
                }
                inputs.add(new Ingredient(new ItemPattern(data.item, data.meta), stack.stackSize));
            }
        }
        if (inputs.isEmpty()) {
            skip("no_item_inputs");
            return null;
        }
        List<ItemStackData> outputs = new ArrayList<ItemStackData>();
        if (recipe.mOutputs != null) {
            for (int i = 0; i < recipe.mOutputs.length; i++) {
                ItemStack output = recipe.mOutputs[i];
                if (output == null || output.getItem() == null || output.stackSize <= 0) continue;
                int chance;
                try {
                    chance = recipe.getOutputChance(i);
                } catch (Throwable t) {
                    chance = 10000;
                }
                if (chance < 10000) {
                    skip("chance_output");
                    continue;
                }
                ItemStackData data = McItemCodec.fromStack(output);
                if (data == null) {
                    skip("unconvertible_output");
                    continue;
                }
                outputs.add(data);
            }
        }
        if (outputs.isEmpty()) {
            skip("no_guaranteed_outputs");
            return null;
        }
        return new RecipeDef(
            "gt:" + mapId + ":" + recipeIndex,
            RecipeDef.KIND_MACHINE,
            mapId,
            inputs,
            outputs,
            recipe.mDuration);
    }

    private static boolean hasFluidInputs(GTRecipe recipe) {
        if (recipe.mFluidInputs != null) {
            for (FluidStack fs : recipe.mFluidInputs) {
                if (fs != null) return true;
            }
        }
        if (recipe.mAltFluidInputs != null) {
            for (FluidStack[] alt : recipe.mAltFluidInputs) {
                if (alt == null) continue;
                for (FluidStack fs : alt) {
                    if (fs != null) return true;
                }
            }
        }
        return false;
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
    public Collection<ItemStackData> knownItems() {
        ensureIndexed();
        return index.knownItems();
    }

    @Override
    public List<String> knownRecipeMaps() {
        ensureIndexed();
        return Collections.unmodifiableList(new ArrayList<String>(indexedIds));
    }

    /** Map ids that were supplied by machines but could not be resolved to a GT RecipeMap. */
    public synchronized List<String> unresolvedMapIds() {
        return new ArrayList<String>(unresolvedIds);
    }

    /** Counts of skipped recipe conversion categories, for diagnostics. */
    public synchronized Map<String, Integer> skipCounts() {
        return new LinkedHashMap<String, Integer>(skipCounts);
    }
}
