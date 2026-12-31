package com.koracan.tea.craft;

import static com.koracan.tea.craft.Fakes.stack;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import org.junit.Test;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.koracan.tea.model.ErrorCodes;
import com.koracan.tea.model.ItemLookup;
import com.koracan.tea.model.Pos;
import com.koracan.tea.model.Roles;
import com.koracan.tea.rpc.RpcException;

public class CraftJobEngineVanillaTest {

    private static final String LOG = "minecraft:log";
    private static final String PLANKS = "minecraft:planks";
    private static final String STICK = "minecraft:stick";

    private static final class Harness {

        final Fakes.FakeWorldGateway gateway = new Fakes.FakeWorldGateway();
        final Fakes.RecordingEventSink events = new Fakes.RecordingEventSink();
        final Fakes.FakeDropSink drops = new Fakes.FakeDropSink();
        final Fakes.TestApiRegistry api = new Fakes.TestApiRegistry();
        final CraftJobEngine engine;
        final Fakes.FakeContainer source;
        final Fakes.FakeContainer dest;

        Harness(Fakes.TestCatalog catalog) {
            RecipePool pool = RecipePool.withAllRecipes(catalog, catalog.lookup);
            engine = new CraftJobEngine(gateway, events, pool, new CraftPlanner(catalog.lookup), drops, catalog.lookup);
            new RecipeApi(catalog, pool, catalog.lookup).register(api);
            new CraftApi(engine, catalog.lookup).register(api);
            new JobApi(engine, catalog.lookup).register(api);
            new ToolApi(new ToolRedemptionService(gateway), catalog.lookup).register(api);
            source = gateway.add(new Fakes.FakeContainer("c-source", "chest", "Chest", new Pos(0, 64, 0, 0), null));
            for (int i = 0; i < 9; i++) source.addSlot(i, Roles.STORAGE, null);
            dest = gateway.add(new Fakes.FakeContainer("c-dest", "chest", "Chest", new Pos(1, 64, 0, 0), null));
            for (int i = 0; i < 9; i++) dest.addSlot(i, Roles.STORAGE, null);
        }

        void tick(int n) {
            for (int i = 0; i < n; i++) {
                gateway.time++;
                engine.onTick();
            }
        }

        JsonObject call(String method, JsonObject params) throws Exception {
            return api.callJson(method, params);
        }

        JsonObject status(String jobId) throws Exception {
            JsonObject p = new JsonObject();
            p.addProperty("jobId", jobId);
            return call("job.status", p);
        }

        String order(String item, int count, String destHandle) throws Exception {
            JsonObject p = new JsonObject();
            p.addProperty("item", item);
            p.addProperty("count", count);
            JsonObject to = new JsonObject();
            to.addProperty("handle", destHandle);
            p.add("to", to);
            return call("craft.order", p).get("jobId")
                .getAsString();
        }

        JsonObject waitTerminal(String jobId, int maxTicks) throws Exception {
            JsonObject status = status(jobId);
            for (int i = 0; i < maxTicks; i++) {
                String state = status.get("state")
                    .getAsString();
                if ("done".equals(state) || "failed".equals(state) || "cancelled".equals(state)) return status;
                tick(1);
                status = status(jobId);
            }
            fail("job " + jobId + " did not finish in " + maxTicks + " ticks; state=" + status);
            return null;
        }
    }

    private static Fakes.TestCatalog vanillaChainCatalog() {
        return new Fakes.TestCatalog(ItemLookup.empty()).add(
            new RecipeDef(
                "vanilla:planks",
                RecipeDef.KIND_VANILLA,
                null,
                Collections.singletonList(new Ingredient(new ItemPattern(LOG, 0), 1)),
                Collections.singletonList(stack(PLANKS, 0, 4)),
                0),
            new RecipeDef(
                "vanilla:sticks",
                RecipeDef.KIND_VANILLA,
                null,
                Collections.singletonList(new Ingredient(new ItemPattern(PLANKS, 0), 2)),
                Collections.singletonList(stack(STICK, 0, 4)),
                0));
    }

    private static Fakes.TestCatalog simpleConversionCatalog(String in, int inCount, String out, int outCount) {
        return new Fakes.TestCatalog(ItemLookup.empty()).add(
            new RecipeDef(
                "vanilla:convert",
                RecipeDef.KIND_VANILLA,
                null,
                Collections.singletonList(new Ingredient(new ItemPattern(in, 0), inCount)),
                Collections.singletonList(stack(out, 0, outCount)),
                0));
    }

    private static JsonObject findByName(JsonArray stacks, String item) {
        for (int i = 0; i < stacks.size(); i++) {
            JsonObject o = stacks.get(i)
                .getAsJsonObject();
            if (item.equals(
                o.get("item")
                    .getAsString()))
                return o;
        }
        return null;
    }

    @Test
    public void craftPlanIsNonMutatingAndOrderExecutesVanillaChainEndToEnd() throws Exception {
        Harness h = new Harness(vanillaChainCatalog());
        h.source.slot(0)
            .set(stack(LOG, 0, 1));

        JsonObject planParams = new JsonObject();
        planParams.addProperty("item", "minecraft:stick");
        planParams.addProperty("count", 4);
        JsonObject plan = h.call("craft.plan", planParams);
        assertTrue(
            plan.get("feasible")
                .getAsBoolean());
        assertEquals(
            4,
            plan.get("count")
                .getAsInt());
        assertEquals(
            STICK,
            plan.get("item")
                .getAsJsonObject()
                .get("item")
                .getAsString());
        assertEquals(
            4,
            plan.get("item")
                .getAsJsonObject()
                .get("count")
                .getAsInt());
        assertEquals(
            2,
            plan.getAsJsonArray("steps")
                .size());
        assertEquals(
            0,
            plan.getAsJsonArray("missing")
                .size());
        assertEquals(
            1,
            h.source.slot(0)
                .get().count); // plan did not mutate stock
        assertTrue(
            h.dest.slots.isEmpty() || h.dest.slot(0)
                .get() == null);
        assertTrue(h.events.events.isEmpty());

        String jobId = h.order("minecraft:stick", 4, "c-dest");
        assertEquals("j1", jobId);
        assertEquals(Collections.singletonList("queued"), h.events.jobStates());
        JsonObject queuedStatus = h.status(jobId);
        assertEquals(
            "queued",
            queuedStatus.get("state")
                .getAsString());
        assertEquals(
            2,
            queuedStatus.getAsJsonObject("progress")
                .get("stepsTotal")
                .getAsInt());

        JsonObject done = h.waitTerminal(jobId, 20);
        assertEquals(
            "done",
            done.get("state")
                .getAsString());
        assertEquals(
            2,
            done.getAsJsonObject("progress")
                .get("stepsDone")
                .getAsInt());
        assertEquals(
            2,
            done.getAsJsonObject("progress")
                .get("stepsTotal")
                .getAsInt());
        assertFalse(done.has("error"));
        assertEquals(Arrays.asList("queued", "running", "done"), h.events.jobStates());
        // Event payload shape.
        Fakes.RecordingEventSink.Event last = h.events.events.get(h.events.events.size() - 1);
        assertEquals("job.state", last.type);
        assertEquals(
            "j1",
            last.data.get("jobId")
                .getAsString());
        assertEquals(
            "done",
            last.data.get("state")
                .getAsString());
        assertEquals(
            "minecraft:stick",
            last.data.get("item")
                .getAsString());
        assertEquals(
            4,
            last.data.get("count")
                .getAsInt());

        assertNull(
            h.source.slot(0)
                .get());
        assertEquals(
            STICK,
            h.dest.slot(0)
                .get().item.registryName());
        assertEquals(
            4,
            h.dest.slot(0)
                .get().count);
        assertEquals(
            PLANKS,
            h.dest.slot(1)
                .get().item.registryName());
        assertEquals(
            2,
            h.dest.slot(1)
                .get().count);

        JsonObject result = done.getAsJsonObject("result");
        JsonObject deliveredSticks = findByName(result.getAsJsonArray("delivered"), STICK);
        assertNotNull(deliveredSticks);
        assertEquals(
            4,
            deliveredSticks.get("count")
                .getAsInt());
        JsonObject deliveredPlanks = findByName(result.getAsJsonArray("delivered"), PLANKS);
        assertNotNull(deliveredPlanks);
        assertEquals(
            2,
            deliveredPlanks.get("count")
                .getAsInt());
        assertEquals(
            4,
            findByName(result.getAsJsonArray("produced"), PLANKS).get("count")
                .getAsInt());
        assertEquals(
            4,
            findByName(result.getAsJsonArray("produced"), STICK).get("count")
                .getAsInt());
        assertEquals(
            0,
            result.getAsJsonArray("leftoverDropped")
                .size());
        assertTrue(h.drops.drops.isEmpty());
    }

    @Test
    public void rootTargetStockIsLeftUntouchedAndFullCountIsCrafted() throws Exception {
        Harness h = new Harness(vanillaChainCatalog());
        h.source.slot(0)
            .set(stack(STICK, 0, 2));
        h.source.slot(1)
            .set(stack(PLANKS, 0, 2));
        String jobId = h.order("minecraft:stick", 4, "c-dest");
        JsonObject done = h.waitTerminal(jobId, 20);
        assertEquals(
            "done",
            done.get("state")
                .getAsString());
        assertEquals(
            2,
            h.source.slot(0)
                .get().count);
        assertNull(
            h.source.slot(1)
                .get());
        // Existing target stock is not reused: all 4 requested sticks are crafted.
        assertEquals(
            4,
            h.dest.slot(0)
                .get().count);
        assertEquals(
            STICK,
            h.dest.slot(0)
                .get().item.registryName());
        assertNull(
            h.dest.slot(1)
                .get());
    }

    @Test
    public void withdrawalPriorityUsesPlainContainersBeforeMachineSlots() throws Exception {
        Harness h = new Harness(simpleConversionCatalog("item:x", 1, "item:z", 1));
        Fakes.FakeContainer machine = h.gateway.add(
            new Fakes.FakeContainer(
                "m-machine",
                "machine",
                "Machine",
                new Pos(2, 64, 0, 0),
                Fakes.machineState(true, false, "", "idle")));
        machine.addSlot(0, Roles.INPUT, stack("item:x", 1));
        machine.addSlot(1, Roles.OUTPUT, stack("item:x", 1));
        h.source.slot(0)
            .set(stack("item:x", 1));

        String jobId = h.order("item:z", 1, "c-dest");
        JsonObject done = h.waitTerminal(jobId, 20);
        assertEquals(
            "done",
            done.get("state")
                .getAsString());
        assertNull(
            h.source.slot(0)
                .get());
        assertEquals(
            "item:x",
            machine.slot(0)
                .get().item.registryName());
        assertEquals(
            "item:x",
            machine.slot(1)
                .get().item.registryName());
        assertEquals(
            "item:z",
            h.dest.slot(0)
                .get().item.registryName());
    }

    @Test
    public void runningMachinesAreNeverUsedAsStock() throws Exception {
        Harness h = new Harness(simpleConversionCatalog("item:x", 1, "item:z", 1));
        Fakes.FakeContainer machine = h.gateway.add(
            new Fakes.FakeContainer(
                "m-machine",
                "machine",
                "Machine",
                new Pos(2, 64, 0, 0),
                Fakes.machineState(true, true, "", "running")));
        machine.addSlot(0, Roles.INPUT, stack("item:x", 1));
        machine.addSlot(1, Roles.OUTPUT, stack("item:x", 1));

        JsonObject planParams = new JsonObject();
        planParams.addProperty("item", "item:z");
        planParams.addProperty("count", 1);
        JsonObject plan = h.call("craft.plan", planParams);
        assertFalse(
            plan.get("feasible")
                .getAsBoolean());
        assertEquals(
            "item:x",
            plan.getAsJsonArray("missing")
                .get(0)
                .getAsJsonObject()
                .get("item")
                .getAsJsonObject()
                .get("item")
                .getAsString());

        // Once idle, the machine slots become eligible again.
        machine.machineState = Fakes.machineState(true, false, "", "idle");
        JsonObject plan2 = h.call("craft.plan", planParams);
        assertTrue(
            plan2.get("feasible")
                .getAsBoolean());
    }

    @Test
    public void destinationSlotRestrictsDeliveryAndLeftoversDrop() throws Exception {
        Harness h = new Harness(vanillaChainCatalog());
        // Use an idle machine input slot as the only stock source so no other plain container exists for fallback.
        h.gateway.remove("c-source");
        Fakes.FakeContainer machine = h.gateway.add(
            new Fakes.FakeContainer(
                "m-source",
                "machine",
                "Machine",
                new Pos(2, 64, 0, 0),
                Fakes.machineState(true, false, "", "idle")));
        machine.addSlot(0, Roles.INPUT, stack(LOG, 0, 1));
        JsonObject params = new JsonObject();
        params.addProperty("item", "minecraft:stick");
        params.addProperty("count", 4);
        JsonObject to = new JsonObject();
        to.addProperty("handle", "c-dest");
        to.addProperty("slot", 2);
        params.add("to", to);
        String jobId = h.call("craft.order", params)
            .get("jobId")
            .getAsString();
        JsonObject done = h.waitTerminal(jobId, 20);
        assertEquals(
            "done",
            done.get("state")
                .getAsString());
        assertEquals(
            STICK,
            h.dest.slot(2)
                .get().item.registryName());
        assertEquals(
            4,
            h.dest.slot(2)
                .get().count);
        assertNull(
            h.dest.slot(0)
                .get());
        assertNull(
            h.dest.slot(1)
                .get());
        // Leftover planks cannot go to the restricted destination slot and no other plain container exists -> drop.
        assertEquals(1, h.drops.drops.size());
        assertEquals(PLANKS, h.drops.drops.get(0).stack.item.registryName());
        assertEquals(2, h.drops.drops.get(0).stack.count);
        assertEquals(h.dest.pos(), h.drops.drops.get(0).pos);
        JsonObject result = done.getAsJsonObject("result");
        assertEquals(
            2,
            findByName(result.getAsJsonArray("leftoverDropped"), PLANKS).get("count")
                .getAsInt());
    }

    @Test
    public void destinationFallbackTriesOtherPlainContainersThenDrops() throws Exception {
        Harness h = new Harness(simpleConversionCatalog("item:x", 1, "item:z", 1));
        h.gateway.remove("c-source");
        // Destination is completely full.
        for (int i = 0; i < 9; i++) h.dest.slot(i)
            .set(stack("minecraft:cobblestone", 0, 64));
        Fakes.FakeContainer machine = h.gateway.add(
            new Fakes.FakeContainer(
                "m-machine",
                "machine",
                "Machine",
                new Pos(2, 64, 0, 0),
                Fakes.machineState(true, false, "", "idle")));
        machine.addSlot(0, Roles.INPUT, stack("item:x", 1));
        Fakes.FakeContainer other = h.gateway
            .add(new Fakes.FakeContainer("c-other", "chest", "Other Chest", new Pos(3, 64, 0, 0), null));
        for (int i = 0; i < 3; i++) other.addSlot(i, Roles.STORAGE, null);

        String jobId = h.order("item:z", 1, "c-dest");
        JsonObject done = h.waitTerminal(jobId, 20);
        assertEquals(
            "done",
            done.get("state")
                .getAsString());
        assertEquals(
            "item:z",
            other.slot(0)
                .get().item.registryName());
        assertEquals(
            1,
            findByName(
                done.getAsJsonObject("result")
                    .getAsJsonArray("delivered"),
                "item:z").get("count")
                    .getAsInt());
        assertTrue(h.drops.drops.isEmpty());

        // Remove the fallback container: use a machine input slot as the only stock source so no other plain
        // container exists after the full destination.
        Harness h2 = new Harness(simpleConversionCatalog("item:x", 1, "item:z", 1));
        h2.gateway.remove("c-source");
        for (int i = 0; i < 9; i++) h2.dest.slot(i)
            .set(stack("minecraft:cobblestone", 0, 64));
        Fakes.FakeContainer machine2 = h2.gateway.add(
            new Fakes.FakeContainer(
                "m-machine",
                "machine",
                "Machine",
                new Pos(2, 64, 0, 0),
                Fakes.machineState(true, false, "", "idle")));
        machine2.addSlot(0, Roles.INPUT, stack("item:x", 1));
        String jobId2 = h2.order("item:z", 1, "c-dest");
        JsonObject done2 = h2.waitTerminal(jobId2, 20);
        assertEquals(
            "done",
            done2.get("state")
                .getAsString());
        assertEquals(1, h2.drops.drops.size());
        assertEquals("item:z", h2.drops.drops.get(0).stack.item.registryName());
        assertEquals(h2.dest.pos(), h2.drops.drops.get(0).pos);
        assertEquals(
            1,
            findByName(
                done2.getAsJsonObject("result")
                    .getAsJsonArray("leftoverDropped"),
                "item:z").get("count")
                    .getAsInt());
    }

    @Test
    public void queuedCancellationAndSingleActiveJobQueueOrder() throws Exception {
        Harness h = new Harness(vanillaChainCatalog());
        h.source.slot(0)
            .set(stack(LOG, 0, 2));
        String j1 = h.order("minecraft:stick", 4, "c-dest");
        String j2 = h.order("minecraft:stick", 4, "c-dest");
        String j3 = h.order("minecraft:stick", 4, "c-dest");
        assertEquals("j1", j1);
        assertEquals("j2", j2);
        assertEquals("j3", j3);

        JsonObject cancelParams = new JsonObject();
        cancelParams.addProperty("jobId", j3);
        assertTrue(
            h.call("job.cancel", cancelParams)
                .get("cancelled")
                .getAsBoolean());
        assertEquals(
            "cancelled",
            h.status(j3)
                .get("state")
                .getAsString());

        // j1 runs and finishes; j2 starts only afterwards; j3 never runs.
        h.tick(1); // j1 starts
        assertEquals(
            "running",
            h.status(j1)
                .get("state")
                .getAsString());
        assertEquals(
            "queued",
            h.status(j2)
                .get("state")
                .getAsString());
        JsonObject done1 = h.waitTerminal(j1, 20);
        assertEquals(
            "done",
            done1.get("state")
                .getAsString());
        JsonObject done2 = h.waitTerminal(j2, 20);
        assertEquals(
            "done",
            done2.get("state")
                .getAsString());
        assertEquals(
            "cancelled",
            h.status(j3)
                .get("state")
                .getAsString());
        // j2's queued state event is followed by running only after j1 done.
        List<String> states = h.events.jobStates();
        int j1Done = -1;
        int j2Running = -1;
        for (int i = 0; i < states.size(); i++) {
            Fakes.RecordingEventSink.Event e = h.events.events.get(i);
            if (!"job.state".equals(e.type)) continue;
            String id = e.data.get("jobId")
                .getAsString();
            String state = e.data.get("state")
                .getAsString();
            if (j1.equals(id) && "done".equals(state) && j1Done < 0) j1Done = i;
            if (j2.equals(id) && "running".equals(state) && j2Running < 0) j2Running = i;
        }
        assertTrue(j1Done >= 0);
        assertTrue(j2Running > j1Done);
        boolean j3EverRan = false;
        for (Fakes.RecordingEventSink.Event e : h.events.events) {
            if ("job.state".equals(e.type) && j3.equals(
                e.data.get("jobId")
                    .getAsString())
                && "running".equals(
                    e.data.get("state")
                        .getAsString()))
                j3EverRan = true;
        }
        assertFalse(j3EverRan);
    }

    @Test
    public void runningCancellationStopsAtNextTickAndDeliversBuffer() throws Exception {
        Harness h = new Harness(vanillaChainCatalog());
        h.source.slot(0)
            .set(stack(LOG, 0, 1));
        String jobId = h.order("minecraft:stick", 4, "c-dest");
        h.tick(1); // queued -> running
        h.tick(1); // init phase (no initial stock)
        h.tick(1); // completes the planks step into the job buffer
        assertEquals(
            1,
            h.status(jobId)
                .getAsJsonObject("progress")
                .get("stepsDone")
                .getAsInt());
        assertNull(
            h.source.slot(0)
                .get());
        assertNull(
            h.dest.slot(0)
                .get());
        assertEquals(
            "running",
            h.status(jobId)
                .get("state")
                .getAsString());

        JsonObject cancel = new JsonObject();
        cancel.addProperty("jobId", jobId);
        assertTrue(
            h.call("job.cancel", cancel)
                .get("cancelled")
                .getAsBoolean());
        assertEquals(
            "running",
            h.status(jobId)
                .get("state")
                .getAsString());
        h.tick(1);
        JsonObject cancelled = h.status(jobId);
        assertEquals(
            "cancelled",
            cancelled.get("state")
                .getAsString());
        assertFalse(cancelled.has("error"));
        assertEquals(Arrays.asList("queued", "running", "cancelled"), h.events.jobStates());
        assertEquals(
            PLANKS,
            h.dest.slot(0)
                .get().item.registryName());
        assertEquals(
            4,
            h.dest.slot(0)
                .get().count);
        JsonObject result = cancelled.getAsJsonObject("result");
        assertEquals(
            4,
            findByName(result.getAsJsonArray("delivered"), PLANKS).get("count")
                .getAsInt());

        // Finished jobs cannot be cancelled again.
        JsonObject cancelAgain = new JsonObject();
        cancelAgain.addProperty("jobId", jobId);
        assertFalse(
            h.call("job.cancel", cancelAgain)
                .get("cancelled")
                .getAsBoolean());
    }

    @Test
    public void stockChangeBeforeStepFailsJobWithClearError() throws Exception {
        Harness h = new Harness(simpleConversionCatalog("item:x", 1, "item:z", 1));
        h.source.slot(0)
            .set(stack("item:x", 1));
        String jobId = h.order("item:z", 1, "c-dest");
        h.tick(1); // running
        h.tick(1); // init
        h.source.slot(0)
            .set(null); // stock changed externally
        h.tick(1); // step fails
        JsonObject failed = h.status(jobId);
        assertEquals(
            "failed",
            failed.get("state")
                .getAsString());
        assertTrue(
            failed.get("error")
                .getAsString()
                .contains("Missing ingredients"));
        assertEquals(Arrays.asList("queued", "running", "failed"), h.events.jobStates());
        assertNull(
            h.dest.slot(0)
                .get());
        assertTrue(h.drops.drops.isEmpty());
    }

    @Test
    public void withdrawalWriteFailureRollsBackAndFailsJob() throws Exception {
        Fakes.TestCatalog catalog = new Fakes.TestCatalog(ItemLookup.empty()).add(
            new RecipeDef(
                "vanilla:pair",
                RecipeDef.KIND_VANILLA,
                null,
                Collections.singletonList(new Ingredient(new ItemPattern("item:x", 0), 2)),
                Collections.singletonList(stack("item:z", 0, 1)),
                0));
        Harness h = new Harness(catalog);
        h.source.slot(0)
            .set(stack("item:x", 1));
        h.source.slot(1)
            .set(stack("item:x", 1));
        h.source.slot(1).setFailures = 1;
        String jobId = h.order("item:z", 1, "c-dest");
        JsonObject failed = h.waitTerminal(jobId, 20);
        assertEquals(
            "failed",
            failed.get("state")
                .getAsString());
        assertTrue(
            failed.get("error")
                .getAsString()
                .contains("rolled back"));
        assertEquals(
            "item:x",
            h.source.slot(0)
                .get().item.registryName());
        assertEquals(
            1,
            h.source.slot(0)
                .get().count);
        assertEquals(
            "item:x",
            h.source.slot(1)
                .get().item.registryName());
        assertEquals(
            1,
            h.source.slot(1)
                .get().count);
        assertNull(
            h.dest.slot(0)
                .get());
    }

    @Test
    public void rootTargetStockDoesNotMakeOrderFeasible() throws Exception {
        Harness h = new Harness(vanillaChainCatalog());
        h.source.slot(0)
            .set(stack(STICK, 0, 4));
        try {
            h.order("minecraft:stick", 4, "c-dest");
            fail("expected craft failed");
        } catch (RpcException e) {
            assertEquals(ErrorCodes.CRAFT_FAILED, e.code);
            assertTrue(e.data instanceof JsonObject);
            JsonArray missing = ((JsonObject) e.data).getAsJsonArray("missing");
            assertEquals(1, missing.size());
            JsonObject missingItem = missing.get(0)
                .getAsJsonObject();
            assertEquals(
                LOG,
                missingItem.getAsJsonObject("item")
                    .get("item")
                    .getAsString());
            assertEquals(
                1,
                missingItem.get("count")
                    .getAsInt());
        }
        assertEquals(
            4,
            h.source.slot(0)
                .get().count);
    }

    @Test
    public void planInfeasibleReturnsCraftFailedOnOrder() throws Exception {
        Harness h = new Harness(vanillaChainCatalog());
        // No log in stock.
        JsonObject params = new JsonObject();
        params.addProperty("item", "minecraft:stick");
        params.addProperty("count", 4);
        JsonObject to = new JsonObject();
        to.addProperty("handle", "c-dest");
        params.add("to", to);
        try {
            h.call("craft.order", params);
            fail("expected craft failed");
        } catch (RpcException e) {
            assertEquals(ErrorCodes.CRAFT_FAILED, e.code);
            assertTrue(e.data instanceof JsonObject);
            assertTrue(
                ((JsonObject) e.data).getAsJsonArray("missing")
                    .size() > 0);
        }
        assertTrue(
            h.gateway.listLoaded()
                .size() == 2);
    }
}
