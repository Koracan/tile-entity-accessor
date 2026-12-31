package com.koracan.tea.craft;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.io.IOException;
import java.util.Arrays;
import java.util.Collections;

import org.junit.Test;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.koracan.tea.model.CompactStacks;
import com.koracan.tea.model.FluidStackData;
import com.koracan.tea.model.ItemLookup;
import com.koracan.tea.model.ItemNameIndex;
import com.koracan.tea.model.ItemRegistryLookup;
import com.koracan.tea.model.ItemStackData;
import com.koracan.tea.model.OreDictionaryLookup;

public class CompactRecipeViewsTest {

    private static ItemLookup lookup(String csv) throws IOException {
        return new ItemLookup(ItemNameIndex.parse(csv), OreDictionaryLookup.NONE, ItemRegistryLookup.NONE);
    }

    private static ItemStackData item(String id, int meta, int count, String display) {
        return new ItemStackData(id, meta, count, display, null, "");
    }

    private static RecipeDef singleIngredientRecipe(String id, Ingredient ingredient, ItemStackData output) {
        return new RecipeDef(
            id,
            RecipeDef.KIND_VANILLA,
            null,
            Collections.singletonList(ingredient),
            Collections.singletonList(output),
            0);
    }

    @Test
    public void recipeViewOmitsDefaultsAndOnlyIncludesFavoriteWhenRequested() {
        RecipeDef recipe = singleIngredientRecipe(
            "vanilla:0",
            new Ingredient(new ItemPattern("minecraft:log", 0), 1),
            item("minecraft:planks", 0, 4, ""));
        CompactStacks.Names emptyNames = new CompactStacks.Names();
        JsonArray view = CraftViews.recipe(recipe, false, true, ItemLookup.empty(), emptyNames);
        assertEquals("[\"vanilla:0\",[\"minecraft:log\"],[\"minecraft:planks*4\"]]", view.toString());
        assertTrue(emptyNames.isEmpty());

        JsonArray favoriteView = CraftViews.recipe(recipe, true, true, ItemLookup.empty(), new CompactStacks.Names());
        assertEquals(4, favoriteView.size());
        assertEquals(
            "{\"fav\":true}",
            favoriteView.get(3)
                .toString());

        JsonArray poolView = CraftViews.recipe(recipe, true, false, ItemLookup.empty(), new CompactStacks.Names());
        assertEquals("[\"vanilla:0\",[\"minecraft:log\"],[\"minecraft:planks*4\"]]", poolView.toString());
    }

    @Test
    public void ingredientCompactCoversCountConsumedAndOptions() {
        RecipeDef recipe = new RecipeDef(
            "vanilla:ingredients",
            RecipeDef.KIND_VANILLA,
            null,
            Arrays.asList(
                new Ingredient(ItemPattern.ore("ingotIron"), 1),
                new Ingredient(new ItemPattern("minecraft:stick", 0), 1),
                new Ingredient(new ItemPattern("minecraft:log", ItemPattern.WILDCARD_META), 1),
                new Ingredient(new ItemPattern("minecraft:stick", 0), 2),
                new Ingredient(new ItemPattern("item:mold", 0), 1, false),
                new Ingredient(Arrays.asList(ItemPattern.ore("ingotIron"), new ItemPattern("minecraft:stick", 0)), 1),
                new Ingredient(
                    Arrays.asList(ItemPattern.ore("ingotIron"), new ItemPattern("minecraft:stick", 0)),
                    3,
                    false)),
            Collections.singletonList(item("item:out", 0, 1, "")),
            0);
        JsonArray view = CraftViews.recipe(recipe, false, true, ItemLookup.empty(), new CompactStacks.Names());
        JsonArray inputs = view.get(1)
            .getAsJsonArray();
        assertEquals(
            "\"#ingotIron\"",
            inputs.get(0)
                .toString());
        assertEquals(
            "\"minecraft:stick\"",
            inputs.get(1)
                .toString());
        assertEquals(
            "\"minecraft:log@-1\"",
            inputs.get(2)
                .toString());
        assertEquals(
            "[2,\"minecraft:stick\"]",
            inputs.get(3)
                .toString());
        assertEquals(
            "[1,\"item:mold\",0]",
            inputs.get(4)
                .toString());
        assertEquals(
            "[1,[\"#ingotIron\",\"minecraft:stick\"]]",
            inputs.get(5)
                .toString());
        assertEquals(
            "[3,[\"#ingotIron\",\"minecraft:stick\"],0]",
            inputs.get(6)
                .toString());
    }

    @Test
    public void recipeMetaCoversEnergyFluidsByproductsChancesAndNames() throws IOException {
        ItemLookup lookup = lookup(
            "Item Name,Item meta,Has NBT,Display Name\n" + "gregtech:gt.metaitem.01,11305,false,钢锭\n"
                + "gregtech:gt.metaitem.01,17305,false,铁粉\n"
                + "minecraft:stick,0,false,木棍\n"
                + "minecraft:bucket,0,false,桶\n");
        RecipeDef recipe = RecipeDef.trusted(
            "gt:press:7",
            RecipeDef.KIND_MACHINE,
            "gt.recipe.press",
            Collections.singletonList(new Ingredient(new ItemPattern("gregtech:gt.metaitem.01", 17305), 2)),
            Arrays.asList(item("gregtech:gt.metaitem.01", 11305, 2, ""), item("minecraft:stick", 0, 1, "")),
            Collections.singletonList(item("minecraft:bucket", 0, 1, "")),
            Collections.singletonList(new FluidStackData("water", 100, "水")),
            Arrays.asList(new FluidStackData("steam", 50, "Steam"), new FluidStackData("oxygen", 25, "Oxygen")),
            Arrays.asList(Integer.valueOf(2500), Integer.valueOf(10000)),
            Arrays.asList(Integer.valueOf(1000), Integer.valueOf(10000)),
            20,
            "LV",
            30,
            1);
        CompactStacks.Names names = new CompactStacks.Names();
        JsonArray view = CraftViews.recipe(recipe, false, true, lookup, names);
        assertEquals(
            "gt:press:7",
            view.get(0)
                .getAsString());
        assertEquals(
            "[[2,\":gmi@17305\"]]",
            view.get(1)
                .toString());
        assertEquals(
            "[\":gmi@11305*2?0.25\",\"minecraft:stick\"]",
            view.get(2)
                .toString());
        JsonObject meta = view.get(3)
            .getAsJsonObject();
        assertEquals(
            "{\"d\":20,\"tier\":\"LV\",\"eu\":30,\"amp\":1,\"fi\":[\"~water*100\"],"
                + "\"by\":[\"minecraft:bucket\"],\"fo\":[\"~steam*50?0.1\",\"~oxygen*25\"]}",
            meta.toString());
        assertFalse(meta.has("fav"));
        JsonObject holder = new JsonObject();
        names.addTo(holder);
        assertEquals(
            "{\":gmi@17305\":\"铁粉\",\":gmi@11305\":\"钢锭\",\"minecraft:stick\":\"木棍\","
                + "\"~water\":\"水\",\"minecraft:bucket\":\"桶\",\"~steam\":\"Steam\",\"~oxygen\":\"Oxygen\"}",
            holder.getAsJsonObject("names")
                .toString());
    }

    @Test
    public void namesDictionaryOmitsEmptyEntries() {
        RecipeDef recipe = singleIngredientRecipe(
            "vanilla:unnamed",
            new Ingredient(new ItemPattern("minecraft:unknown", 0), 1),
            item("minecraft:other", 0, 1, ""));
        CompactStacks.Names names = new CompactStacks.Names();
        CraftViews.recipe(recipe, false, true, ItemLookup.empty(), names);
        JsonObject out = new JsonObject();
        names.addTo(out);
        assertFalse(out.has("names"));
    }

    @Test
    public void craftPlanUsesShortStepsMissingArraysAndNames() {
        RecipeDef planksRecipe = new RecipeDef(
            "vanilla:planks",
            RecipeDef.KIND_VANILLA,
            null,
            Collections.singletonList(new Ingredient(new ItemPattern("minecraft:log", 0), 1)),
            Collections.singletonList(item("minecraft:planks", 0, 4, "Planks")),
            12);
        CraftStep step = new CraftStep(
            planksRecipe,
            1,
            Collections.singletonList(item("minecraft:log", 0, 1, "Log")),
            Collections.singletonList(item("minecraft:planks", 0, 4, "Planks")));
        CraftPlan plan = new CraftPlan(
            true,
            Collections.singletonList(step),
            Collections.<MissingItem>emptyList(),
            item("minecraft:stick", 0, 4, "Stick"),
            4);
        JsonObject json = CraftViews.plan(plan, ItemLookup.empty());
        assertEquals(
            "minecraft:stick*4",
            json.get("item")
                .getAsString());
        assertEquals(
            4,
            json.get("count")
                .getAsInt());
        assertTrue(
            json.get("feasible")
                .getAsBoolean());
        assertEquals(
            "[[\"vanilla:planks\",1,[\"minecraft:log\"],[\"minecraft:planks*4\"],12]]",
            json.getAsJsonArray("steps")
                .toString());
        assertFalse(json.has("missing"));
        assertEquals(
            "{\"minecraft:stick\":\"Stick\",\"minecraft:log\":\"Log\",\"minecraft:planks\":\"Planks\"}",
            json.getAsJsonObject("names")
                .toString());

        CraftPlan infeasible = new CraftPlan(
            false,
            Collections.<CraftStep>emptyList(),
            Arrays.asList(MissingItem.ore("ingotIron", 2), new MissingItem(item("minecraft:ingot", 0, 1, "Ingot"), 3)),
            item("minecraft:gear", 1, 2, "Gear"),
            2);
        JsonObject bad = CraftViews.plan(infeasible, ItemLookup.empty());
        assertFalse(
            bad.get("feasible")
                .getAsBoolean());
        assertEquals(
            "minecraft:gear@1*2",
            bad.get("item")
                .getAsString());
        assertEquals(
            "[]",
            bad.getAsJsonArray("steps")
                .toString());
        assertEquals(
            "[[\"#ingotIron\",2],[\"minecraft:ingot\",3]]",
            bad.getAsJsonArray("missing")
                .toString());
        assertEquals(
            "{\"minecraft:gear@1\":\"Gear\",\"minecraft:ingot\":\"Ingot\"}",
            bad.getAsJsonObject("names")
                .toString());
    }
}
