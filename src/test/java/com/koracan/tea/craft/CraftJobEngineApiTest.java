package com.koracan.tea.craft;

import static com.koracan.tea.craft.Fakes.stack;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import java.util.Arrays;
import java.util.Collections;

import org.junit.Test;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.koracan.tea.model.ErrorCodes;
import com.koracan.tea.model.FakeOreDictionary;
import com.koracan.tea.model.FluidStackData;
import com.koracan.tea.model.ItemLookup;
import com.koracan.tea.model.ItemNameIndex;
import com.koracan.tea.model.ItemRegistryLookup;
import com.koracan.tea.model.OreDictionaryLookup;
import com.koracan.tea.model.Pos;
import com.koracan.tea.model.Roles;
import com.koracan.tea.rpc.RpcException;

public class CraftJobEngineApiTest {

    private static final class Harness {

        final Fakes.FakeWorldGateway gateway = new Fakes.FakeWorldGateway();
        final Fakes.RecordingEventSink events = new Fakes.RecordingEventSink();
        final Fakes.FakeDropSink drops = new Fakes.FakeDropSink();
        final Fakes.TestApiRegistry api = new Fakes.TestApiRegistry();
        final CraftJobEngine engine;
        final Fakes.FakeContainer chest;

        Harness(Fakes.TestCatalog catalog) {
            this(catalog, RecipePool.withAllRecipes(catalog, catalog.lookup));
        }

        Harness(Fakes.TestCatalog catalog, RecipePool pool) {
            engine = new CraftJobEngine(gateway, events, pool, new CraftPlanner(catalog.lookup), drops, catalog.lookup);
            new RecipeApi(catalog, pool, catalog.lookup).register(api);
            new CraftApi(engine, catalog.lookup).register(api);
            new JobApi(engine, catalog.lookup).register(api);
            new ToolApi(new ToolRedemptionService(gateway), catalog.lookup).register(api);
            chest = gateway.add(new Fakes.FakeContainer("c-chest", "chest", "Chest", new Pos(0, 64, 0, 0), null));
            for (int i = 0; i < 9; i++) chest.addSlot(i, Roles.STORAGE, null);
        }

        JsonObject call(String method, JsonObject params) throws Exception {
            return api.callJson(method, params);
        }
    }

    private static void expectCode(int code, RunnableWithException action) throws Exception {
        try {
            action.run();
            fail("expected RpcException " + code);
        } catch (RpcException e) {
            assertEquals(code, e.code);
        }
    }

    private interface RunnableWithException {

        void run() throws Exception;
    }

    private static Fakes.TestCatalog simpleCatalog(String in, String out) {
        return new Fakes.TestCatalog(ItemLookup.empty()).add(
            new RecipeDef(
                "vanilla:convert",
                RecipeDef.KIND_VANILLA,
                null,
                Collections.singletonList(new Ingredient(new ItemPattern(in, 0), 1)),
                Collections.singletonList(stack(out, 0, 1)),
                0));
    }

    private static JsonObject orderParams(Object item, Object count, String handle) {
        JsonObject params = new JsonObject();
        if (item instanceof String) params.addProperty("item", (String) item);
        else if (item instanceof Number) params.addProperty("item", (Number) item);
        if (count instanceof String) params.addProperty("count", (String) count);
        else if (count instanceof Number) params.addProperty("count", (Number) count);
        if (handle != null) {
            JsonObject to = new JsonObject();
            to.addProperty("handle", handle);
            params.add("to", to);
        }
        return params;
    }

    private static JsonObject longTag(long value) {
        JsonObject tag = new JsonObject();
        tag.addProperty("type", "long");
        tag.addProperty("value", Long.toString(value));
        return tag;
    }

    private static com.koracan.tea.model.ItemStackData gtSaw(long maxDamage, long damage) {
        JsonObject statsValue = new JsonObject();
        statsValue.add("MaxDamage", longTag(maxDamage));
        statsValue.add("Damage", longTag(damage));
        JsonObject stats = new JsonObject();
        stats.addProperty("type", "compound");
        stats.add("value", statsValue);
        JsonObject rootValue = new JsonObject();
        rootValue.add("GT.ToolStats", stats);
        JsonObject root = new JsonObject();
        root.addProperty("type", "compound");
        root.add("value", rootValue);
        return new com.koracan.tea.model.ItemStackData(ToolRedemption.GT_TOOL_ITEM, 10, 1, "", root, "digest");
    }

    @Test
    public void toolRedeemRpcConvertsToolAndValidatesParams() throws Exception {
        final Harness h = new Harness(simpleCatalog("item:x", "item:z"));
        h.chest.slot(2).stack = gtSaw(10000L, 1000L);
        JsonObject params = new JsonObject();
        JsonObject from = new JsonObject();
        from.addProperty("handle", "c-chest");
        from.addProperty("slot", 2);
        params.add("from", from);
        params.addProperty("dryRun", true);
        JsonObject dry = h.call("tool.redeem", params);
        assertTrue(
            dry.get("dryRun")
                .getAsBoolean());
        assertEquals(
            45,
            dry.get("uses")
                .getAsInt());
        assertEquals(ToolRedemption.GT_TOOL_ITEM, h.chest.slot(2).stack.item);
        params.remove("dryRun");
        JsonObject done = h.call("tool.redeem", params);
        assertFalse(
            done.get("dryRun")
                .getAsBoolean());
        assertEquals(ToolRedemption.SINGLE_USE_TOOL_ITEM, h.chest.slot(2).stack.item);
        assertEquals(45, h.chest.slot(2).stack.count);
        JsonObject missingSlot = new JsonObject();
        JsonObject badFrom = new JsonObject();
        badFrom.addProperty("handle", "c-chest");
        missingSlot.add("from", badFrom);
        expectCode(-32602, new RunnableWithException() {

            @Override
            public void run() throws Exception {
                h.call("tool.redeem", missingSlot);
            }
        });
        JsonObject portParams = new JsonObject();
        JsonObject portFrom = new JsonObject();
        portFrom.addProperty("handle", "c-chest");
        portFrom.addProperty("port", 0);
        portParams.add("from", portFrom);
        expectCode(-32602, new RunnableWithException() {

            @Override
            public void run() throws Exception {
                h.call("tool.redeem", portParams);
            }
        });
    }

    @Test
    public void craftPlanRejectsInvalidParams() throws Exception {
        final Harness h = new Harness(simpleCatalog("item:x", "item:z"));
        expectCode(-32602, new RunnableWithException() {

            @Override
            public void run() throws Exception {
                h.call("craft.plan", null);
            }
        });
        expectCode(-32602, new RunnableWithException() {

            @Override
            public void run() throws Exception {
                JsonObject p = new JsonObject();
                p.addProperty("count", 1);
                h.call("craft.plan", p);
            }
        });
        JsonObject wrongType = orderParams(Integer.valueOf(3), Integer.valueOf(1), null);
        expectCode(-32602, callPlan(h, wrongType));
        JsonObject zero = orderParams("item:z", Integer.valueOf(0), null);
        expectCode(-32602, callPlan(h, zero));
        JsonObject negative = orderParams("item:z", Integer.valueOf(-2), null);
        expectCode(-32602, callPlan(h, negative));
        JsonObject stringCount = orderParams("item:z", "4", null);
        expectCode(-32602, callPlan(h, stringCount));
        JsonObject floatCount = new JsonObject();
        floatCount.addProperty("item", "item:z");
        floatCount.addProperty("count", 1.5);
        expectCode(-32602, callPlan(h, floatCount));
        JsonObject overflow = new JsonObject();
        overflow.addProperty("item", "item:z");
        overflow.addProperty("count", 5000000000L);
        expectCode(-32602, callPlan(h, overflow));
        JsonObject emptyItem = orderParams("  ", Integer.valueOf(1), null);
        expectCode(-32602, callPlan(h, emptyItem));
    }

    private static RunnableWithException callPlan(final Harness h, final JsonObject params) {
        return new RunnableWithException() {

            @Override
            public void run() throws Exception {
                h.call("craft.plan", params);
            }
        };
    }

    @Test
    public void craftPlanResolvesNotFoundAndAmbiguous() throws Exception {
        final Harness h = new Harness(simpleCatalog("item:x", "item:z"));
        JsonObject unknown = orderParams("item:nope", Integer.valueOf(1), null);
        expectCode(ErrorCodes.NOT_FOUND, callPlan(h, unknown));

        final Harness ambiguous = new Harness(
            new Fakes.TestCatalog(ItemLookup.empty()).add(
                new RecipeDef(
                    "r0",
                    RecipeDef.KIND_VANILLA,
                    null,
                    Collections.singletonList(new Ingredient(new ItemPattern("item:x", 0), 1)),
                    Collections.singletonList(stack("minecraft:planks", 0, 1)),
                    0),
                new RecipeDef(
                    "r1",
                    RecipeDef.KIND_VANILLA,
                    null,
                    Collections.singletonList(new Ingredient(new ItemPattern("item:x", 0), 1)),
                    Collections.singletonList(stack("minecraft:planks", 1, 1)),
                    0)));
        JsonObject ambiguousParams = orderParams("minecraft:planks", Integer.valueOf(1), null);
        try {
            ambiguous.call("craft.plan", ambiguousParams);
            fail("expected ambiguous");
        } catch (RpcException e) {
            assertEquals(ErrorCodes.AMBIGUOUS, e.code);
            assertTrue(e.data instanceof JsonArray);
            assertEquals(2, ((JsonArray) e.data).size());
        }
    }

    @Test
    public void craftOrderRejectsInvalidParamsAndUnknownHandleOrSlot() throws Exception {
        final Harness h = new Harness(simpleCatalog("item:x", "item:z"));
        expectCode(-32602, new RunnableWithException() {

            @Override
            public void run() throws Exception {
                h.call("craft.order", orderParams("item:z", Integer.valueOf(1), null));
            }
        });
        JsonObject toWrongType = new JsonObject();
        toWrongType.addProperty("item", "item:z");
        toWrongType.addProperty("count", 1);
        toWrongType.addProperty("to", "c-chest");
        expectCode(-32602, callOrder(h, toWrongType));
        JsonObject toWithoutHandle = new JsonObject();
        toWithoutHandle.addProperty("item", "item:z");
        toWithoutHandle.addProperty("count", 1);
        toWithoutHandle.add("to", new JsonObject());
        expectCode(-32602, callOrder(h, toWithoutHandle));
        JsonObject negSlot = new JsonObject();
        negSlot.addProperty("item", "item:z");
        negSlot.addProperty("count", 1);
        JsonObject to = new JsonObject();
        to.addProperty("handle", "c-chest");
        to.addProperty("slot", -1);
        negSlot.add("to", to);
        expectCode(-32602, callOrder(h, negSlot));
        JsonObject badSlot = new JsonObject();
        badSlot.addProperty("item", "item:z");
        badSlot.addProperty("count", 1);
        JsonObject to2 = new JsonObject();
        to2.addProperty("handle", "c-chest");
        to2.addProperty("slot", 99);
        badSlot.add("to", to2);
        expectCode(-32602, callOrder(h, badSlot));
        expectCode(ErrorCodes.UNKNOWN_HANDLE, new RunnableWithException() {

            @Override
            public void run() throws Exception {
                h.call("craft.order", orderParams("item:z", Integer.valueOf(1), "c-nope"));
            }
        });
    }

    private static RunnableWithException callOrder(final Harness h, final JsonObject params) {
        return new RunnableWithException() {

            @Override
            public void run() throws Exception {
                h.call("craft.order", params);
            }
        };
    }

    @Test
    public void jobStatusCancelAndListValidateParamsAndShapes() throws Exception {
        final Harness h = new Harness(simpleCatalog("item:x", "item:z"));
        h.chest.slot(0)
            .set(stack("item:x", 1));
        expectCode(-32602, new RunnableWithException() {

            @Override
            public void run() throws Exception {
                h.call("job.status", new JsonObject());
            }
        });
        expectCode(ErrorCodes.NOT_FOUND, new RunnableWithException() {

            @Override
            public void run() throws Exception {
                JsonObject p = new JsonObject();
                p.addProperty("jobId", "j99");
                h.call("job.status", p);
            }
        });
        expectCode(ErrorCodes.NOT_FOUND, new RunnableWithException() {

            @Override
            public void run() throws Exception {
                JsonObject p = new JsonObject();
                p.addProperty("jobId", "j99");
                h.call("job.cancel", p);
            }
        });
        JsonObject emptyList = h.call("job.list", new JsonObject());
        assertEquals(
            0,
            emptyList.getAsJsonArray("jobs")
                .size());
        assertFalse(emptyList.has("activeJobId"));

        JsonObject order = orderParams("item:z", Integer.valueOf(1), "c-chest");
        String jobId = h.call("craft.order", order)
            .get("jobId")
            .getAsString();
        JsonObject listQueued = h.call("job.list", null);
        assertEquals(
            1,
            listQueued.getAsJsonArray("jobs")
                .size());
        assertEquals(
            "queued",
            listQueued.getAsJsonArray("jobs")
                .get(0)
                .getAsJsonObject()
                .get("state")
                .getAsString());

        h.gateway.time++;
        h.engine.onTick();
        JsonObject listRunning = h.call("job.list", new JsonObject());
        assertEquals(
            jobId,
            listRunning.get("activeJobId")
                .getAsString());
        JsonObject statusParams = new JsonObject();
        statusParams.addProperty("jobId", jobId);
        JsonObject status = h.call("job.status", statusParams);
        assertEquals(
            "running",
            status.get("state")
                .getAsString());
        assertEquals(
            1,
            status.getAsJsonObject("progress")
                .get("stepsTotal")
                .getAsInt());
        assertEquals(
            0,
            status.getAsJsonObject("progress")
                .get("stepsDone")
                .getAsInt());
        assertEquals(
            "vanilla:convert",
            status.getAsJsonObject("progress")
                .get("currentStep")
                .getAsString());
    }

    @Test
    public void craftingRequiresRecipeInFavoritePool() throws Exception {
        final Fakes.TestCatalog catalog = simpleCatalog("item:x", "item:z");
        final RecipePool pool = new RecipePool(catalog, null, catalog.lookup);
        final Harness h = new Harness(catalog, pool);
        h.chest.slot(0)
            .set(stack("item:x", 1));

        JsonObject planParams = new JsonObject();
        planParams.addProperty("item", "item:z");
        planParams.addProperty("count", 1);
        try {
            h.call("craft.plan", planParams);
            fail("expected NOT_FOUND when pool is empty");
        } catch (RpcException e) {
            assertEquals(ErrorCodes.NOT_FOUND, e.code);
            assertTrue(
                e.getMessage(),
                e.getMessage()
                    .contains("favorite recipe pool"));
        }

        JsonObject findParams = new JsonObject();
        findParams.addProperty("item", "item:z");
        JsonObject found = h.call("recipe.find", findParams);
        assertEquals(
            1,
            found.get("total")
                .getAsInt());
        JsonArray recipe = found.getAsJsonArray("recipes")
            .get(0)
            .getAsJsonArray();
        assertEquals(
            "vanilla:convert",
            recipe.get(0)
                .getAsString());
        assertEquals(3, recipe.size());

        JsonObject addParams = new JsonObject();
        addParams.addProperty("recipeId", "vanilla:convert");
        assertTrue(
            h.call("recipe.pool.add", addParams)
                .get("added")
                .getAsBoolean());
        assertFalse(
            h.call("recipe.pool.add", addParams)
                .get("added")
                .getAsBoolean());

        JsonObject foundAfter = h.call("recipe.find", findParams);
        assertTrue(
            foundAfter.getAsJsonArray("recipes")
                .get(0)
                .getAsJsonArray()
                .get(3)
                .getAsJsonObject()
                .get("fav")
                .getAsBoolean());
        JsonObject listed = h.call("recipe.pool.list", new JsonObject());
        assertEquals(
            1,
            listed.getAsJsonArray("recipes")
                .size());
        assertEquals(
            0,
            listed.getAsJsonArray("unresolved")
                .size());

        JsonObject plan = h.call("craft.plan", planParams);
        assertTrue(
            plan.get("feasible")
                .getAsBoolean());
        assertEquals(
            "vanilla:convert",
            plan.getAsJsonArray("steps")
                .get(0)
                .getAsJsonArray()
                .get(0)
                .getAsString());

        JsonObject removeParams = new JsonObject();
        removeParams.addProperty("recipeId", "vanilla:convert");
        assertTrue(
            h.call("recipe.pool.remove", removeParams)
                .get("removed")
                .getAsBoolean());
        expectCode(ErrorCodes.NOT_FOUND, new RunnableWithException() {

            @Override
            public void run() throws Exception {
                h.call("craft.plan", planParams);
            }
        });
    }

    @Test
    public void recipeGetAndPoolAddRejectUnknownRecipeIds() throws Exception {
        final Fakes.TestCatalog catalog = simpleCatalog("item:x", "item:z");
        final Harness h = new Harness(catalog, new RecipePool(catalog, null, catalog.lookup));
        JsonObject getParams = new JsonObject();
        getParams.addProperty("recipeId", "vanilla:nope");
        expectCode(ErrorCodes.NOT_FOUND, new RunnableWithException() {

            @Override
            public void run() throws Exception {
                h.call("recipe.get", getParams);
            }
        });
        final JsonObject addParams = new JsonObject();
        addParams.addProperty("recipeId", "vanilla:nope");
        expectCode(ErrorCodes.NOT_FOUND, new RunnableWithException() {

            @Override
            public void run() throws Exception {
                h.call("recipe.pool.add", addParams);
            }
        });
        assertEquals(
            0,
            h.call("recipe.pool.list", new JsonObject())
                .getAsJsonArray("recipes")
                .size());
    }

    @Test
    public void recipeGetShowsOutputChancesOnlyWhenBelowFull() throws Exception {
        Fakes.TestCatalog catalog = new Fakes.TestCatalog(ItemLookup.empty()).add(
            new RecipeDef(
                "gt:centrifuge:0",
                RecipeDef.KIND_MACHINE,
                "gt.recipe.centrifuge",
                Collections.singletonList(new Ingredient(new ItemPattern("item:x", 0), 1)),
                Arrays.asList(stack("item:z", 0, 1), stack("item:guaranteed", 0, 2)),
                Collections.<com.koracan.tea.model.ItemStackData>emptyList(),
                Collections.singletonList(new FluidStackData("water", 100, "Water")),
                Arrays.asList(new FluidStackData("steam", 50, "Steam"), new FluidStackData("oxygen", 25, "Oxygen")),
                Arrays.asList(Integer.valueOf(1000), Integer.valueOf(10000)),
                Arrays.asList(Integer.valueOf(2500), Integer.valueOf(10000)),
                20));
        Harness h = new Harness(catalog, new RecipePool(catalog, null, catalog.lookup));
        JsonObject params = new JsonObject();
        params.addProperty("recipeId", "gt:centrifuge:0");
        JsonObject envelope = h.call("recipe.get", params);
        JsonArray recipe = envelope.getAsJsonArray("recipe");

        JsonArray outputs = recipe.get(2)
            .getAsJsonArray();
        assertEquals(
            "item:z?0.1",
            outputs.get(0)
                .getAsString());
        assertEquals(
            "item:guaranteed*2",
            outputs.get(1)
                .getAsString());
        JsonObject meta = recipe.get(3)
            .getAsJsonObject();
        assertEquals(
            20,
            meta.get("d")
                .getAsInt());
        assertFalse(meta.has("fav"));

        JsonArray fluidInputs = meta.getAsJsonArray("fi");
        assertEquals(
            "~water*100",
            fluidInputs.get(0)
                .getAsString());
        JsonArray fluidOutputs = meta.getAsJsonArray("fo");
        assertEquals(
            "~steam*50?0.25",
            fluidOutputs.get(0)
                .getAsString());
        assertEquals(
            "~oxygen*25",
            fluidOutputs.get(1)
                .getAsString());
        JsonObject names = envelope.getAsJsonObject("names");
        assertEquals(
            "Water",
            names.get("~water")
                .getAsString());
        assertEquals(
            "Steam",
            names.get("~steam")
                .getAsString());
        assertEquals(
            "Oxygen",
            names.get("~oxygen")
                .getAsString());
    }

    @Test
    public void recipeGetIncludesChineseNamesAndKeepsItemIdentity() throws Exception {
        ItemLookup lookup = new ItemLookup(
            ItemNameIndex.parse(
                "Item Name,Item ID,Item meta,Has NBT,Display Name\n" + "gregtech:gt.metaitem.01,1,17305,false,测试输入\n"
                    + "minecraft:stick,1,0,false,木棍\n"
                    + "gregtech:gt.metaitem.01,1,11305,false,测试输出\n"),
            OreDictionaryLookup.NONE,
            ItemRegistryLookup.NONE);
        Fakes.TestCatalog catalog = new Fakes.TestCatalog(lookup).add(
            new RecipeDef(
                "vanilla:gt",
                RecipeDef.KIND_VANILLA,
                null,
                Collections.singletonList(
                    new Ingredient(
                        java.util.Arrays.asList(
                            new ItemPattern("gregtech:gt.metaitem.01", 17305),
                            new ItemPattern("minecraft:stick", 0)),
                        1)),
                Collections.singletonList(
                    new com.koracan.tea.model.ItemStackData("gregtech:gt.metaitem.01", 11305, 1, "", null, "")),
                0));
        Harness h = new Harness(catalog, new RecipePool(catalog, null, catalog.lookup));
        JsonObject params = new JsonObject();
        params.addProperty("recipeId", "vanilla:gt");
        JsonObject envelope = h.call("recipe.get", params);
        JsonArray recipe = envelope.getAsJsonArray("recipe");
        assertEquals(
            "vanilla:gt",
            recipe.get(0)
                .getAsString());
        JsonArray ingredient = recipe.get(1)
            .getAsJsonArray()
            .get(0)
            .getAsJsonArray();
        assertEquals(
            1,
            ingredient.get(0)
                .getAsInt());
        JsonArray options = ingredient.get(1)
            .getAsJsonArray();
        assertEquals(
            ":gmi@17305",
            options.get(0)
                .getAsString());
        assertEquals(
            "minecraft:stick",
            options.get(1)
                .getAsString());
        assertEquals(
            ":gmi@11305",
            recipe.get(2)
                .getAsJsonArray()
                .get(0)
                .getAsString());
        JsonObject names = envelope.getAsJsonObject("names");
        assertEquals(
            "测试输入",
            names.get(":gmi@17305")
                .getAsString());
        assertEquals(
            "木棍",
            names.get("minecraft:stick")
                .getAsString());
        assertEquals(
            "测试输出",
            names.get(":gmi@11305")
                .getAsString());
    }

    @Test
    public void recipeFindSupportsUsesMachineFiltersAndFluids() throws Exception {
        Fakes.TestCatalog catalog = new Fakes.TestCatalog(ItemLookup.empty()).add(
            new RecipeDef(
                "vanilla:convert",
                RecipeDef.KIND_VANILLA,
                null,
                Collections.singletonList(new Ingredient(new ItemPattern("item:x", 0), 1)),
                Collections.singletonList(stack("item:z", 0, 1)),
                0),
            RecipeDef.trusted(
                "gt:press:0",
                RecipeDef.KIND_MACHINE,
                "gt.recipe.press",
                Arrays.asList(
                    new Ingredient(new ItemPattern("item:x", 0), 2),
                    new Ingredient(new ItemPattern("item:mold", 0), 1, false)),
                Collections.singletonList(stack("item:y", 0, 1)),
                Collections.<com.koracan.tea.model.ItemStackData>emptyList(),
                Collections.singletonList(new FluidStackData("water", 100, "Water")),
                Collections.singletonList(new FluidStackData("steam", 100, "Steam")),
                null,
                null,
                20,
                "LV",
                30,
                1));
        Harness h = new Harness(catalog, new RecipePool(catalog, null, catalog.lookup));

        JsonObject usesParams = new JsonObject();
        usesParams.addProperty("item", "item:x");
        usesParams.addProperty("direction", "uses");
        JsonObject uses = h.call("recipe.find", usesParams);
        assertEquals(
            2,
            uses.get("total")
                .getAsInt());
        JsonArray usedRecipes = uses.getAsJsonArray("recipes");
        assertEquals(
            "vanilla:convert",
            usedRecipes.get(0)
                .getAsJsonArray()
                .get(0)
                .getAsString());
        assertEquals(
            "gt:press:0",
            usedRecipes.get(1)
                .getAsJsonArray()
                .get(0)
                .getAsString());
        assertEquals(
            3,
            usedRecipes.get(0)
                .getAsJsonArray()
                .size());

        JsonObject machineUsesParams = new JsonObject();
        machineUsesParams.addProperty("item", "item:x");
        machineUsesParams.addProperty("direction", "uses");
        machineUsesParams.addProperty("kind", "machine");
        assertEquals(
            1,
            h.call("recipe.find", machineUsesParams)
                .get("total")
                .getAsInt());

        JsonObject mapUsesParams = new JsonObject();
        mapUsesParams.addProperty("item", "item:x");
        mapUsesParams.addProperty("direction", "uses");
        mapUsesParams.addProperty("mapId", "gt.recipe.other");
        assertEquals(
            0,
            h.call("recipe.find", mapUsesParams)
                .get("total")
                .getAsInt());

        JsonObject moldUsesParams = new JsonObject();
        moldUsesParams.addProperty("item", "item:mold");
        moldUsesParams.addProperty("direction", "uses");
        JsonObject moldUses = h.call("recipe.find", moldUsesParams);
        assertEquals(
            1,
            moldUses.get("total")
                .getAsInt());
        assertEquals(
            "gt:press:0",
            moldUses.getAsJsonArray("recipes")
                .get(0)
                .getAsJsonArray()
                .get(0)
                .getAsString());

        JsonObject machineProducesParams = new JsonObject();
        machineProducesParams.addProperty("item", "item:y");
        machineProducesParams.addProperty("kind", "machine");
        assertEquals(
            1,
            h.call("recipe.find", machineProducesParams)
                .get("total")
                .getAsInt());

        JsonObject getParams = new JsonObject();
        getParams.addProperty("recipeId", "gt:press:0");
        JsonObject envelope = h.call("recipe.get", getParams);
        JsonArray recipe = envelope.getAsJsonArray("recipe");
        assertEquals(
            "gt:press:0",
            recipe.get(0)
                .getAsString());
        JsonArray inputs = recipe.get(1)
            .getAsJsonArray();
        JsonArray firstInput = inputs.get(0)
            .getAsJsonArray();
        assertEquals(
            2,
            firstInput.get(0)
                .getAsInt());
        assertEquals(
            "item:x",
            firstInput.get(1)
                .getAsString());
        assertEquals(2, firstInput.size());
        JsonArray secondInput = inputs.get(1)
            .getAsJsonArray();
        assertEquals(
            1,
            secondInput.get(0)
                .getAsInt());
        assertEquals(
            "item:mold",
            secondInput.get(1)
                .getAsString());
        assertEquals(
            0,
            secondInput.get(2)
                .getAsInt());
        assertEquals(3, secondInput.size());
        assertEquals(
            "item:y",
            recipe.get(2)
                .getAsJsonArray()
                .get(0)
                .getAsString());
        JsonObject meta = recipe.get(3)
            .getAsJsonObject();
        assertEquals(
            20,
            meta.get("d")
                .getAsInt());
        assertEquals(
            "LV",
            meta.get("tier")
                .getAsString());
        assertEquals(
            30,
            meta.get("eu")
                .getAsInt());
        assertEquals(
            1,
            meta.get("amp")
                .getAsInt());
        assertEquals(
            "~steam*100",
            meta.getAsJsonArray("fo")
                .get(0)
                .getAsString());
        assertEquals(
            "~water*100",
            meta.getAsJsonArray("fi")
                .get(0)
                .getAsString());

        JsonObject addParams = new JsonObject();
        addParams.addProperty("recipeId", "gt:press:0");
        assertTrue(
            h.call("recipe.pool.add", addParams)
                .get("added")
                .getAsBoolean());
        JsonObject listed = h.call("recipe.pool.list", new JsonObject());
        assertEquals(
            1,
            listed.getAsJsonArray("recipes")
                .size());
        assertEquals(
            "gt:press:0",
            listed.getAsJsonArray("recipes")
                .get(0)
                .getAsJsonArray()
                .get(0)
                .getAsString());
        assertFalse(
            listed.getAsJsonArray("recipes")
                .get(0)
                .getAsJsonArray()
                .get(3)
                .getAsJsonObject()
                .has("fav"));
        try {
            h.call("craft.plan", orderParams("item:y", Integer.valueOf(1), null));
            fail("machine recipes must not be used by recursive crafting");
        } catch (RpcException e) {
            assertEquals(ErrorCodes.NOT_FOUND, e.code);
        }

        JsonObject badDirection = new JsonObject();
        badDirection.addProperty("item", "item:x");
        badDirection.addProperty("direction", "sideways");
        expectCode(-32602, new RunnableWithException() {

            @Override
            public void run() throws Exception {
                h.call("recipe.find", badDirection);
            }
        });
        JsonObject badKind = new JsonObject();
        badKind.addProperty("item", "item:x");
        badKind.addProperty("kind", "furnace");
        expectCode(-32602, new RunnableWithException() {

            @Override
            public void run() throws Exception {
                h.call("recipe.find", badKind);
            }
        });
    }

    @Test
    public void recipeViewsShowOreOptionsAndRecipeFindAcceptsOreQueries() throws Exception {
        FakeOreDictionary ores = new FakeOreDictionary().register("ingotIron", "minecraft:iron_ingot", 0);
        ItemLookup lookup = new ItemLookup(ItemNameIndex.empty(), ores, ItemRegistryLookup.NONE);
        {
            Fakes.TestCatalog catalog = new Fakes.TestCatalog(lookup).add(
                new RecipeDef(
                    "vanilla:ore_plate",
                    RecipeDef.KIND_VANILLA,
                    null,
                    Collections.singletonList(new Ingredient(ItemPattern.ore("ingotIron"), 2)),
                    Collections.singletonList(stack("item:plate", 0, 1)),
                    0));
            Harness h = new Harness(catalog, new RecipePool(catalog, null, catalog.lookup));
            JsonObject getParams = new JsonObject();
            getParams.addProperty("recipeId", "vanilla:ore_plate");
            JsonObject envelope = h.call("recipe.get", getParams);
            JsonArray recipe = envelope.getAsJsonArray("recipe");
            JsonArray ingredient = recipe.get(1)
                .getAsJsonArray()
                .get(0)
                .getAsJsonArray();
            assertEquals(
                2,
                ingredient.get(0)
                    .getAsInt());
            assertEquals(
                "#ingotIron",
                ingredient.get(1)
                    .getAsString());
            assertEquals(2, ingredient.size());

            JsonObject byOre = new JsonObject();
            byOre.addProperty("item", "ingotIron");
            byOre.addProperty("direction", "uses");
            assertEquals(
                1,
                h.call("recipe.find", byOre)
                    .get("total")
                    .getAsInt());

            JsonObject byMember = new JsonObject();
            byMember.addProperty("item", "minecraft:iron_ingot");
            byMember.addProperty("direction", "uses");
            assertEquals(
                1,
                h.call("recipe.find", byMember)
                    .get("total")
                    .getAsInt());
        }
    }

    @Test
    public void recipeFindUsesSeparatesInputMetasAndIncludesWildcardPatterns() throws Exception {
        Fakes.TestCatalog catalog = new Fakes.TestCatalog(ItemLookup.empty()).add(
            new RecipeDef(
                "vanilla:meta0",
                RecipeDef.KIND_VANILLA,
                null,
                Collections.singletonList(new Ingredient(new ItemPattern("item:x", 0), 1)),
                Collections.singletonList(stack("item:out0", 0, 1)),
                0),
            new RecipeDef(
                "vanilla:meta1",
                RecipeDef.KIND_VANILLA,
                null,
                Collections.singletonList(new Ingredient(new ItemPattern("item:x", 1), 1)),
                Collections.singletonList(stack("item:out1", 0, 1)),
                0),
            new RecipeDef(
                "vanilla:wild",
                RecipeDef.KIND_VANILLA,
                null,
                Collections.singletonList(new Ingredient(new ItemPattern("item:x", ItemPattern.WILDCARD_META), 1)),
                Collections.singletonList(stack("item:out2", 0, 1)),
                0));
        Harness h = new Harness(catalog, new RecipePool(catalog, null, catalog.lookup));
        JsonObject meta0 = new JsonObject();
        meta0.addProperty("item", "item:x@0");
        meta0.addProperty("direction", "uses");
        JsonObject found0 = h.call("recipe.find", meta0);
        assertEquals(
            2,
            found0.get("total")
                .getAsInt());
        assertEquals(
            "vanilla:meta0",
            found0.getAsJsonArray("recipes")
                .get(0)
                .getAsJsonArray()
                .get(0)
                .getAsString());
        assertEquals(
            "vanilla:wild",
            found0.getAsJsonArray("recipes")
                .get(1)
                .getAsJsonArray()
                .get(0)
                .getAsString());

        JsonObject meta1 = new JsonObject();
        meta1.addProperty("item", "item:x@1");
        meta1.addProperty("direction", "uses");
        JsonObject found1 = h.call("recipe.find", meta1);
        assertEquals(
            2,
            found1.get("total")
                .getAsInt());
        assertEquals(
            "vanilla:meta1",
            found1.getAsJsonArray("recipes")
                .get(0)
                .getAsJsonArray()
                .get(0)
                .getAsString());
        assertEquals(
            "vanilla:wild",
            found1.getAsJsonArray("recipes")
                .get(1)
                .getAsJsonArray()
                .get(0)
                .getAsString());
    }

    @Test
    public void recipeFindAndPoolListWrapViewsWithNamesAndPoolListOmitsFavorite() throws Exception {
        final ItemLookup lookup = new ItemLookup(
            ItemNameIndex.parse(
                "Item Name,Item meta,Has NBT,Display Name\n" + "minecraft:log,0,false,原木\n"
                    + "minecraft:planks,0,false,木板\n"),
            OreDictionaryLookup.NONE,
            ItemRegistryLookup.NONE);
        Fakes.TestCatalog catalog = new Fakes.TestCatalog(lookup).add(
            new RecipeDef(
                "vanilla:planks",
                RecipeDef.KIND_VANILLA,
                null,
                Collections.singletonList(new Ingredient(new ItemPattern("minecraft:log", 0), 1)),
                Collections
                    .singletonList(new com.koracan.tea.model.ItemStackData("minecraft:planks", 0, 4, "", null, "")),
                0));
        final Harness h = new Harness(catalog, new RecipePool(catalog, null, lookup));
        JsonObject findParams = new JsonObject();
        findParams.addProperty("item", "minecraft:planks");
        JsonObject found = h.call("recipe.find", findParams);
        JsonObject findNames = found.getAsJsonObject("names");
        assertEquals(
            "原木",
            findNames.get("minecraft:log")
                .getAsString());
        assertEquals(
            "木板",
            findNames.get("minecraft:planks")
                .getAsString());
        JsonArray view = found.getAsJsonArray("recipes")
            .get(0)
            .getAsJsonArray();
        assertEquals("[\"vanilla:planks\",[\"minecraft:log\"],[\"minecraft:planks*4\"]]", view.toString());

        JsonObject addParams = new JsonObject();
        addParams.addProperty("recipeId", "vanilla:planks");
        h.call("recipe.pool.add", addParams);
        JsonObject listed = h.call("recipe.pool.list", new JsonObject());
        JsonArray poolView = listed.getAsJsonArray("recipes")
            .get(0)
            .getAsJsonArray();
        assertEquals("[\"vanilla:planks\",[\"minecraft:log\"],[\"minecraft:planks*4\"]]", poolView.toString());
        assertEquals(
            "木板",
            listed.getAsJsonObject("names")
                .get("minecraft:planks")
                .getAsString());
    }
}
