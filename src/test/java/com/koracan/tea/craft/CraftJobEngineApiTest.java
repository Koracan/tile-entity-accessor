package com.koracan.tea.craft;

import static com.koracan.tea.craft.Fakes.stack;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import java.util.Collections;

import org.junit.Test;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.koracan.tea.model.ErrorCodes;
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
            this(catalog, RecipePool.withAllRecipes(catalog));
        }

        Harness(Fakes.TestCatalog catalog, RecipePool pool) {
            engine = new CraftJobEngine(gateway, events, catalog, pool, new CraftPlanner(), drops);
            engine.register(api);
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
        return new Fakes.TestCatalog().add(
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

    @Test
    public void registersAllCraftAndJobMethods() {
        Harness h = new Harness(simpleCatalog("item:x", "item:z"));
        assertTrue(h.api.methods.containsKey("craft.plan"));
        assertTrue(h.api.methods.containsKey("craft.order"));
        assertTrue(h.api.methods.containsKey("recipe.find"));
        assertTrue(h.api.methods.containsKey("recipe.get"));
        assertTrue(h.api.methods.containsKey("recipe.pool.list"));
        assertTrue(h.api.methods.containsKey("recipe.pool.add"));
        assertTrue(h.api.methods.containsKey("recipe.pool.remove"));
        assertTrue(h.api.methods.containsKey("recipe.pool.clear"));
        assertTrue(h.api.methods.containsKey("recipe.pool.reload"));
        assertTrue(h.api.methods.containsKey("job.status"));
        assertTrue(h.api.methods.containsKey("job.list"));
        assertTrue(h.api.methods.containsKey("job.cancel"));
        assertTrue(h.api.methods.containsKey("tool.redeem"));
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
            new Fakes.TestCatalog().add(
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
        final RecipePool pool = new RecipePool(catalog, null);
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
        JsonObject recipe = found.getAsJsonArray("recipes")
            .get(0)
            .getAsJsonObject();
        assertEquals(
            "vanilla:convert",
            recipe.get("id")
                .getAsString());
        assertFalse(
            recipe.get("favorite")
                .getAsBoolean());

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
                .getAsJsonObject()
                .get("favorite")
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
                .getAsJsonObject()
                .get("recipe")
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
        final Harness h = new Harness(catalog, new RecipePool(catalog, null));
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
}
