package com.koracan.tea.craft.vanilla;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;

import net.minecraft.block.Block;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.item.crafting.CraftingManager;
import net.minecraft.item.crafting.IRecipe;
import net.minecraft.item.crafting.ShapedRecipes;
import net.minecraft.item.crafting.ShapelessRecipes;
import net.minecraftforge.oredict.OreDictionary;
import net.minecraftforge.oredict.ShapedOreRecipe;
import net.minecraftforge.oredict.ShapelessOreRecipe;

import com.koracan.tea.craft.Ingredient;
import com.koracan.tea.craft.ItemPattern;
import com.koracan.tea.craft.McItemCodec;
import com.koracan.tea.craft.RecipeCatalog;
import com.koracan.tea.craft.RecipeDef;
import com.koracan.tea.craft.RecipeIndex;
import com.koracan.tea.model.ItemStackData;

/**
 * Recipe catalog built from vanilla/Forge crafted recipes in {@link CraftingManager}. Ore dictionary alternatives
 * are expanded into explicit item pattern options; custom IRecipe implementations that cannot be introspected are
 * skipped. Construct once after recipes are registered.
 */
public final class VanillaRecipeSource implements RecipeCatalog {

    private final RecipeIndex index = new RecipeIndex();
    private final List<String> skipped = new ArrayList<String>();

    public VanillaRecipeSource() {
        this(
            CraftingManager.getInstance()
                .getRecipeList());
    }

    public VanillaRecipeSource(List<IRecipe> recipes) {
        if (recipes == null) return;
        for (int i = 0; i < recipes.size(); i++) {
            IRecipe recipe = recipes.get(i);
            if (recipe == null) continue;
            try {
                RecipeDef def = convert(i, recipe);
                if (def != null) index.add(def);
            } catch (Throwable t) {
                // Introspection failure on a modded recipe should never break the catalog.
                skipped.add(
                    "vanilla:" + i
                        + " ("
                        + t.getClass()
                            .getSimpleName()
                        + ")");
            }
        }
    }

    private static RecipeDef convert(int index, IRecipe recipe) {
        ItemStack output;
        try {
            output = recipe.getRecipeOutput();
        } catch (Throwable t) {
            return null;
        }
        if (output == null || output.getItem() == null || output.stackSize <= 0) return null;
        ItemStackData outputData = McItemCodec.fromStack(output);
        if (outputData == null) return null;

        List<Ingredient> inputs = extractInputs(recipe);
        if (inputs == null || inputs.isEmpty()) return null;
        return new RecipeDef(
            "vanilla:" + index,
            RecipeDef.KIND_VANILLA,
            null,
            inputs,
            Collections.singletonList(outputData),
            0);
    }

    private static List<Ingredient> extractInputs(IRecipe recipe) {
        List<Ingredient> inputs = new ArrayList<Ingredient>();
        if (recipe instanceof ShapedOreRecipe) {
            Object[] grid = ((ShapedOreRecipe) recipe).getInput();
            if (grid == null) return null;
            for (Object cell : grid) {
                if (!addCell(cell, inputs)) return null;
            }
            return inputs;
        }
        if (recipe instanceof ShapelessOreRecipe) {
            ArrayList<Object> cells = ((ShapelessOreRecipe) recipe).getInput();
            if (cells == null) return null;
            for (Object cell : cells) {
                if (!addCell(cell, inputs)) return null;
            }
            return inputs;
        }
        if (recipe instanceof ShapedRecipes) {
            ItemStack[] grid = ((ShapedRecipes) recipe).recipeItems;
            if (grid == null) return null;
            for (ItemStack cell : grid) {
                if (!addCell(cell, inputs)) return null;
            }
            return inputs;
        }
        if (recipe instanceof ShapelessRecipes) {
            List<ItemStack> cells = ((ShapelessRecipes) recipe).recipeItems;
            if (cells == null) return null;
            for (ItemStack cell : cells) {
                if (!addCell(cell, inputs)) return null;
            }
            return inputs;
        }
        // Unknown IRecipe implementation: skip cleanly.
        return null;
    }

    /** Adds one ingredient slot occurrence; null cells mean an empty shaped grid cell and are ignored. */
    private static boolean addCell(Object cell, List<Ingredient> inputs) {
        if (cell == null) return true;
        // Recipes that use a tool/durable item or an item that returns a container item (GT saw/hammer/file
        // crafting recipes, buckets, ...) are treated as guarded crafting recipes: in GTNH the tool is typically a
        // catalyst whose durability is consumed instead of being consumed outright. The planner has no
        // tool/durability concept, so skip these recipes instead of consuming the whole tool.
        if (containsToolOrContainerItem(cell)) return false;
        LinkedHashMap<String, ItemPattern> options = new LinkedHashMap<String, ItemPattern>();
        if (!collectOptions(cell, options)) return false;
        if (options.isEmpty()) return false;
        inputs.add(new Ingredient(new ArrayList<ItemPattern>(options.values()), 1));
        return true;
    }

    static boolean containsToolOrContainerItem(Object value) {
        if (value == null) return false;
        if (value instanceof ItemStack) {
            return isToolOrContainerItem((ItemStack) value);
        }
        if (value instanceof List) {
            for (Object child : (List<?>) value) {
                if (containsToolOrContainerItem(child)) return true;
            }
            return false;
        }
        if (value instanceof Object[]) {
            for (Object child : (Object[]) value) {
                if (containsToolOrContainerItem(child)) return true;
            }
            return false;
        }
        return false;
    }

    static boolean isToolOrContainerItem(ItemStack stack) {
        if (stack == null) return false;
        Item item = stack.getItem();
        if (item == null) return false;
        try {
            if (item.isDamageable()) return true;
            // GT and other modded tools store durability in NBT/meta and rely on Forge's container-item hook to
            // return a damaged copy; Item.isDamageable() is false for them (for example any item with subtypes).
            return item.hasContainerItem(stack);
        } catch (Throwable t) {
            // Unknown broken item: be conservative and treat the recipe as guarded instead of eating a tool.
            return true;
        }
    }

    private static boolean collectOptions(Object value, LinkedHashMap<String, ItemPattern> out) {
        if (value == null) return true;
        if (value instanceof ItemStack) {
            ItemStackData data = McItemCodec.fromStack((ItemStack) value, true);
            if (data == null) return false;
            ItemPattern pattern = new ItemPattern(data.item, data.meta);
            if (!out.containsKey(pattern.key())) out.put(pattern.key(), pattern);
            return true;
        }
        if (value instanceof List) {
            for (Object child : (List<?>) value) {
                if (!collectOptions(child, out)) return false;
            }
            return true;
        }
        if (value instanceof Object[]) {
            for (Object child : (Object[]) value) {
                if (!collectOptions(child, out)) return false;
            }
            return true;
        }
        if (value instanceof String) {
            List<ItemStack> ores;
            try {
                ores = OreDictionary.getOres((String) value);
            } catch (Throwable t) {
                return false;
            }
            if (ores == null) return false;
            for (ItemStack ore : ores) {
                if (!collectOptions(ore, out)) return false;
            }
            return true;
        }
        if (value instanceof Item) {
            return collectOptions(new ItemStack((Item) value), out);
        }
        if (value instanceof Block) {
            return collectOptions(new ItemStack((Block) value), out);
        }
        return false;
    }

    @Override
    public List<RecipeDef> recipesFor(ItemStackData target) {
        return index.recipesFor(target);
    }

    @Override
    public Collection<ItemStackData> knownItems() {
        return index.knownItems();
    }

    @Override
    public Collection<RecipeDef> allRecipes() {
        return index.allRecipes();
    }

    @Override
    public RecipeDef recipeById(String id) {
        return index.recipeById(id);
    }

    @Override
    public List<String> knownRecipeMaps() {
        return Collections.emptyList();
    }

    /** Recipe ids that could not be introspected (for diagnostics/tests). */
    public List<String> skippedRecipes() {
        return Collections.unmodifiableList(skipped);
    }
}
