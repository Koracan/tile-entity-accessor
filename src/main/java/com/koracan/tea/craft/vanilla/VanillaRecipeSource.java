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
import com.koracan.tea.model.ItemLookup;
import com.koracan.tea.model.ItemQuery;
import com.koracan.tea.model.ItemStackData;

/**
 * Recipe catalog built from vanilla/Forge crafted recipes in {@link CraftingManager}. Ore dictionary alternatives
 * are expanded into explicit item pattern options; custom IRecipe implementations that cannot be introspected are
 * skipped. Construct once after recipes are registered.
 */
public final class VanillaRecipeSource implements RecipeCatalog {

    private final RecipeIndex index;
    private final List<String> skipped = new ArrayList<String>();

    public VanillaRecipeSource(ItemLookup lookup) {
        this(
            CraftingManager.getInstance()
                .getRecipeList(),
            lookup);
    }

    public VanillaRecipeSource(List<IRecipe> recipes, ItemLookup lookup) {
        this.index = new RecipeIndex(1024, lookup);
        if (recipes == null) return;
        for (int i = 0; i < recipes.size(); i++) {
            IRecipe recipe = recipes.get(i);
            if (recipe == null) continue;
            try {
                RecipeDef def = convert(i, recipe, lookup);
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

    private static RecipeDef convert(int index, IRecipe recipe, ItemLookup lookup) {
        ItemStack output;
        try {
            output = recipe.getRecipeOutput();
        } catch (Throwable t) {
            return null;
        }
        if (output == null || output.getItem() == null || output.stackSize <= 0) return null;
        ItemStackData outputData = McItemCodec.fromStack(output);
        if (outputData == null) return null;

        List<Ingredient> inputs = new ArrayList<Ingredient>();
        List<ItemStackData> byproducts = new ArrayList<ItemStackData>();
        if (!extractInputs(recipe, inputs, byproducts, lookup)) return null;
        if (inputs.isEmpty()) return null;
        return RecipeDef.trusted(
            "vanilla:" + index,
            RecipeDef.KIND_VANILLA,
            null,
            inputs,
            Collections.singletonList(outputData),
            byproducts,
            0);
    }

    /** Returns true when every input cell could be converted; fills inputs and container-return byproducts. */
    private static boolean extractInputs(IRecipe recipe, List<Ingredient> inputs, List<ItemStackData> byproducts,
        ItemLookup lookup) {
        if (recipe instanceof ShapedOreRecipe) {
            Object[] grid = ((ShapedOreRecipe) recipe).getInput();
            if (grid == null) return false;
            for (Object cell : grid) {
                if (!addCell(cell, inputs, byproducts, lookup)) return false;
            }
            return true;
        }
        if (recipe instanceof ShapelessOreRecipe) {
            ArrayList<Object> cells = ((ShapelessOreRecipe) recipe).getInput();
            if (cells == null) return false;
            for (Object cell : cells) {
                if (!addCell(cell, inputs, byproducts, lookup)) return false;
            }
            return true;
        }
        if (recipe instanceof ShapedRecipes) {
            ItemStack[] grid = ((ShapedRecipes) recipe).recipeItems;
            if (grid == null) return false;
            for (ItemStack cell : grid) {
                if (!addCell(cell, inputs, byproducts, lookup)) return false;
            }
            return true;
        }
        if (recipe instanceof ShapelessRecipes) {
            List<ItemStack> cells = ((ShapelessRecipes) recipe).recipeItems;
            if (cells == null) return false;
            for (ItemStack cell : cells) {
                if (!addCell(cell, inputs, byproducts, lookup)) return false;
            }
            return true;
        }
        // Unknown IRecipe implementation: skip cleanly.
        return false;
    }

    /** Adds one ingredient slot occurrence; null cells mean an empty shaped grid cell and are ignored. */
    private static boolean addCell(Object cell, List<Ingredient> inputs, List<ItemStackData> byproducts,
        ItemLookup lookup) {
        if (cell == null) return true;
        // A single explicit container item (for example a water bucket) is consumable: the recipe returns its
        // container item (an empty bucket) after crafting. Record that return as a byproduct so planning and job
        // execution do not lose it. Choice lists keep filtering containers/tools because returns would depend on
        // which alternative is chosen.
        if (cell instanceof ItemStack) {
            ItemStack stack = (ItemStack) cell;
            if (isToolItem(stack)) return false;
            ItemStack container = containerReturn(stack);
            if (container != null) {
                ItemStackData containerData = McItemCodec.fromStack(container, false);
                if (containerData == null || containerData.count <= 0) return false;
                byproducts.add(containerData);
                return addSingleOption(stack, inputs);
            }
        }
        // A recipe cell may be a single stack (must be safely consumable) or an ore-dictionary/choice list (unsafe
        // alternatives such as durable GT tools are filtered out, leaving consumable alternatives such as GigaGramFab
        // single-use tools; if no safe alternative remains the whole recipe is skipped).
        boolean single = !(cell instanceof List) && !(cell instanceof Object[]);
        List<ItemStack> rawOptions = new ArrayList<ItemStack>();
        if (!collectRawOptions(cell, rawOptions, single)) return false;
        if (!rawOptions.isEmpty() && !containsToolOrContainerItem(cell)) {
            List<ItemStackData> originalMembers = new ArrayList<ItemStackData>();
            if (collectAllStacks(cell, originalMembers)) {
                String oreName = lookup.findOreName(originalMembers);
                if (oreName != null) {
                    inputs.add(new Ingredient(Collections.singletonList(ItemPattern.ore(oreName)), 1));
                    return true;
                }
            }
        }
        LinkedHashMap<String, ItemPattern> options = new LinkedHashMap<String, ItemPattern>();
        for (ItemStack raw : rawOptions) {
            if (raw == null) continue;
            ItemStackData data = McItemCodec.fromStack(raw, true);
            if (data == null) return false;
            ItemPattern pattern = new ItemPattern(data.item, data.meta);
            if (!options.containsKey(pattern.key())) options.put(pattern.key(), pattern);
        }
        if (options.isEmpty()) return false;
        inputs.add(new Ingredient(new ArrayList<ItemPattern>(options.values()), 1));
        return true;
    }

    private static boolean addSingleOption(ItemStack stack, List<Ingredient> inputs) {
        ItemStackData data = McItemCodec.fromStack(stack, true);
        if (data == null) return false;
        inputs.add(new Ingredient(Collections.singletonList(new ItemPattern(data.item, data.meta)), 1));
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
        if (value instanceof String) {
            List<ItemStack> ores;
            try {
                ores = OreDictionary.getOres((String) value);
            } catch (Throwable t) {
                return true;
            }
            return containsToolOrContainerItem(ores);
        }
        return false;
    }

    /** Flattens every item stack in a recipe cell without filtering or converting to recipe options. */
    private static boolean collectAllStacks(Object value, List<ItemStackData> out) {
        if (value == null) return true;
        if (value instanceof ItemStack) {
            ItemStackData data = McItemCodec.fromStack((ItemStack) value, true);
            if (data == null) return false;
            out.add(data);
            return true;
        }
        if (value instanceof List) {
            for (Object child : (List<?>) value) {
                if (!collectAllStacks(child, out)) return false;
            }
            return true;
        }
        if (value instanceof Object[]) {
            for (Object child : (Object[]) value) {
                if (!collectAllStacks(child, out)) return false;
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
            for (ItemStack ore : ores) {
                if (!collectAllStacks(ore, out)) return false;
            }
            return true;
        }
        if (value instanceof Item) return collectAllStacks(new ItemStack((Item) value), out);
        if (value instanceof Block) return collectAllStacks(new ItemStack((Block) value), out);
        return false;
    }

    /** True for durable tools and container items; used to filter unsafe alternatives in choice lists. */
    static boolean isToolOrContainerItem(ItemStack stack) {
        return isToolItem(stack) || containerReturn(stack) != null;
    }

    /**
     * True for durable tools, including modded tools that report themselves through the container-item hook (GT
     * tools return a damaged copy of the same item/meta). Throws are treated conservatively as tools.
     */
    static boolean isToolItem(ItemStack stack) {
        if (stack == null) return false;
        Item item = stack.getItem();
        if (item == null) return false;
        try {
            if (item.isDamageable()) return true;
            if (!item.hasContainerItem(stack)) return false;
            ItemStack container = item.getContainerItem(stack);
            if (container == null || container.getItem() == null) return true;
            // Same item and same meta means the hook is returning the tool itself (a damaged copy).
            return container.getItem() == item && container.getItemDamage() == stack.getItemDamage();
        } catch (Throwable t) {
            // Unknown broken item: be conservative and treat the recipe as guarded instead of eating a tool.
            return true;
        }
    }

    /**
     * Returns the guaranteed container item a non-tool ingredient gives back after crafting, or null when the stack
     * is not a simple container item.
     */
    static ItemStack containerReturn(ItemStack stack) {
        if (stack == null) return null;
        Item item = stack.getItem();
        if (item == null) return null;
        try {
            if (item.isDamageable() || !item.hasContainerItem(stack)) return null;
            ItemStack container = item.getContainerItem(stack);
            if (container == null || container.getItem() == null || container.stackSize <= 0) return null;
            if (container.getItem() == item && container.getItemDamage() == stack.getItemDamage()) return null;
            return container;
        } catch (Throwable t) {
            return null;
        }
    }

    /**
     * Collects usable consumable stacks from a recipe cell. When {@code rejectUnsafe} is true a tool/container stack
     * fails the cell; otherwise such alternatives are filtered out and remaining safe alternatives are kept.
     */
    static boolean collectRawOptions(Object value, List<ItemStack> out, boolean rejectUnsafe) {
        if (value == null) return true;
        if (value instanceof ItemStack) {
            ItemStack stack = (ItemStack) value;
            if (isToolOrContainerItem(stack)) return !rejectUnsafe;
            out.add(stack);
            return true;
        }
        if (value instanceof List) {
            for (Object child : (List<?>) value) {
                if (!collectRawOptions(child, out, false)) return false;
            }
            return true;
        }
        if (value instanceof Object[]) {
            for (Object child : (Object[]) value) {
                if (!collectRawOptions(child, out, false)) return false;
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
                if (!collectRawOptions(ore, out, false)) return false;
            }
            return true;
        }
        if (value instanceof Item) {
            return collectRawOptions(new ItemStack((Item) value), out, rejectUnsafe);
        }
        if (value instanceof Block) {
            return collectRawOptions(new ItemStack((Block) value), out, rejectUnsafe);
        }
        return false;
    }

    @Override
    public List<RecipeDef> recipesFor(ItemStackData target) {
        return index.recipesFor(target);
    }

    @Override
    public List<RecipeDef> recipesUsing(ItemStackData target) {
        return index.recipesUsing(target);
    }

    @Override
    public List<RecipeDef> recipesUsingOre(String oreName) {
        return index.recipesUsingOre(oreName);
    }

    @Override
    public List<RecipeDef> recipesUsingPrototypes(List<ItemStackData> targets) {
        return index.findRecipesUsingPrototypes(targets);
    }

    @Override
    public Collection<ItemStackData> knownItems() {
        return index.knownItems();
    }

    @Override
    public List<ItemStackData> matchingPrototypes(ItemQuery.Compiled query, boolean usesInputs) {
        return index.findMatchingPrototypes(query, usesInputs);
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
