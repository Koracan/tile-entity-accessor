package com.koracan.bea.craft;

import static com.koracan.bea.craft.Fakes.stack;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import java.util.Arrays;
import java.util.Collections;

import org.junit.Test;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.koracan.bea.model.Pos;
import com.koracan.bea.model.Roles;

public class CraftJobEngineMachineTest {

    private static final String MAP_ID = "gt.recipe.test";
    private static final String X = "item:x";
    private static final String Y = "item:y";

    private static final class Harness {

        final Fakes.FakeWorldGateway gateway = new Fakes.FakeWorldGateway();
        final Fakes.RecordingEventSink events = new Fakes.RecordingEventSink();
        final Fakes.FakeDropSink drops = new Fakes.FakeDropSink();
        final Fakes.TestApiRegistry api = new Fakes.TestApiRegistry();
        final CraftJobEngine engine;
        final Fakes.FakeContainer source;
        final Fakes.FakeContainer dest;

        Harness(Fakes.TestCatalog catalog) {
            engine = new CraftJobEngine(gateway, events, catalog, new CraftPlanner(), drops);
            engine.register(api);
            source = gateway.add(new Fakes.FakeContainer("c-source", "chest", "Chest", new Pos(0, 64, 0, 0), null));
            for (int i = 0; i < 9; i++) source.addSlot(i, Roles.STORAGE, null);
            dest = gateway.add(new Fakes.FakeContainer("c-dest", "chest", "Chest", new Pos(1, 64, 0, 0), null));
            for (int i = 0; i < 9; i++) dest.addSlot(i, Roles.STORAGE, null);
        }

        Fakes.FakeContainer addMachine(int inputSlots) {
            Fakes.FakeContainer machine = gateway.add(
                new Fakes.FakeContainer(
                    "m-machine",
                    "machine",
                    "Test Machine",
                    new Pos(2, 64, 0, 0),
                    Fakes.machineState(true, false, "", "idle")));
            machine.recipeMapIds.add(MAP_ID);
            for (int i = 0; i < inputSlots; i++) machine.addSlot(i, Roles.INPUT, null);
            Fakes.FakeSlot out = machine.addSlot(inputSlots, Roles.OUTPUT, null);
            out.canInsert = false;
            return machine;
        }

        void tick(int n) {
            for (int i = 0; i < n; i++) {
                gateway.time++;
                engine.onTick();
            }
        }

        String order(String item, int count, String destHandle) throws Exception {
            JsonObject p = new JsonObject();
            p.addProperty("item", item);
            p.addProperty("count", count);
            JsonObject to = new JsonObject();
            to.addProperty("handle", destHandle);
            p.add("to", to);
            return api.callJson("craft.order", p)
                .get("jobId")
                .getAsString();
        }

        JsonObject status(String jobId) throws Exception {
            JsonObject p = new JsonObject();
            p.addProperty("jobId", jobId);
            return api.callJson("job.status", p);
        }
    }

    private static Fakes.TestCatalog machineCatalog(int duration) {
        return new Fakes.TestCatalog().add(
            new RecipeDef(
                "gt:" + MAP_ID + ":0",
                RecipeDef.KIND_MACHINE,
                MAP_ID,
                Collections.singletonList(new Ingredient(new ItemPattern(X, 0), 1)),
                Collections.singletonList(stack(Y, 0, 1)),
                duration));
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
    public void machineRecipeExecutionInsertsWaitsExtractsAndDelivers() throws Exception {
        Harness h = new Harness(machineCatalog(10));
        Fakes.FakeContainer machine = h.addMachine(2);
        h.source.slot(0)
            .set(stack(X, 1));
        String jobId = h.order(Y, 1, "c-dest");

        h.tick(1); // start
        h.tick(1); // init
        h.tick(1); // prepare machine step: insert inputs, wait for start
        assertNull(
            h.source.slot(0)
                .get());
        assertEquals(
            X,
            machine.slot(0)
                .get().item);
        assertEquals(
            1,
            machine.slot(0)
                .get().count);
        JsonObject running = h.status(jobId);
        assertEquals(
            "running",
            running.get("state")
                .getAsString());
        assertEquals(
            "gt:" + MAP_ID + ":0",
            running.getAsJsonObject("progress")
                .get("currentStep")
                .getAsString());
        assertEquals(0, machine.machineState.progress);

        h.tick(1); // poll while idle: still waiting
        assertEquals(
            "running",
            h.status(jobId)
                .get("state")
                .getAsString());

        machine.machineState = Fakes.machineState(true, true, "", "working");
        h.tick(1); // sees running -> wait run
        assertEquals(
            "running",
            h.status(jobId)
                .get("state")
                .getAsString());
        h.tick(2); // still running
        assertEquals(
            "running",
            h.status(jobId)
                .get("state")
                .getAsString());

        machine.machineState = Fakes.machineState(true, false, "", "idle");
        machine.slot(2)
            .set(stack(Y, 1));
        h.tick(1); // extracts output, completes step
        assertNull(
            machine.slot(2)
                .get());
        assertEquals(
            "running",
            h.status(jobId)
                .get("state")
                .getAsString());
        assertEquals(
            1,
            h.status(jobId)
                .getAsJsonObject("progress")
                .get("stepsDone")
                .getAsInt());

        h.tick(2); // phase deliver + finish
        JsonObject done = h.status(jobId);
        assertEquals(
            "done",
            done.get("state")
                .getAsString());
        assertEquals(Arrays.asList("queued", "running", "done"), h.events.jobStates());
        assertEquals(
            Y,
            h.dest.slot(0)
                .get().item);
        assertEquals(
            1,
            h.dest.slot(0)
                .get().count);
        JsonObject result = done.getAsJsonObject("result");
        assertEquals(
            1,
            findByName(result.getAsJsonArray("produced"), Y).get("count")
                .getAsInt());
        assertEquals(
            1,
            findByName(result.getAsJsonArray("delivered"), Y).get("count")
                .getAsInt());
        assertTrue(h.drops.drops.isEmpty());
    }

    @Test
    public void noIdleFormedMachineFailsImmediately() throws Exception {
        Harness h = new Harness(machineCatalog(10));
        Fakes.FakeContainer machine = h.addMachine(2);
        machine.machineState = Fakes.machineState(true, true, "", "busy");
        h.source.slot(0)
            .set(stack(X, 1));
        String jobId = h.order(Y, 1, "c-dest");
        h.tick(1);
        h.tick(1);
        h.tick(1);
        JsonObject failed = h.status(jobId);
        assertEquals(
            "failed",
            failed.get("state")
                .getAsString());
        assertTrue(
            failed.get("error")
                .getAsString()
                .contains("No idle formed machine"));
        assertTrue(
            failed.get("error")
                .getAsString()
                .contains(MAP_ID));
        assertEquals(
            X,
            h.source.slot(0)
                .get().item);
        assertNull(
            machine.slot(0)
                .get());
        assertNull(
            h.dest.slot(0)
                .get());
        assertEquals(Arrays.asList("queued", "running", "failed"), h.events.jobStates());
    }

    @Test
    public void malformedMachineFailsAsNoIdleFormedMachine() throws Exception {
        Harness h = new Harness(machineCatalog(10));
        Fakes.FakeContainer machine = h.addMachine(2);
        machine.machineState = Fakes.machineState(false, false, "structure incomplete", "structure incomplete");
        h.source.slot(0)
            .set(stack(X, 1));
        String jobId = h.order(Y, 1, "c-dest");
        h.tick(3);
        JsonObject failed = h.status(jobId);
        assertEquals(
            "failed",
            failed.get("state")
                .getAsString());
        assertTrue(
            failed.get("error")
                .getAsString()
                .contains("No idle formed machine"));
    }

    @Test
    public void machineWithNoInputSpaceWaitsThenTimesOutWithoutWithdrawing() throws Exception {
        Harness h = new Harness(machineCatalog(10));
        Fakes.FakeContainer machine = h.addMachine(2);
        machine.slot(0)
            .set(stack("minecraft:cobblestone", 64));
        machine.slot(1)
            .set(stack("minecraft:cobblestone", 64));
        h.source.slot(0)
            .set(stack(X, 1));
        String jobId = h.order(Y, 1, "c-dest");
        h.tick(3); // prepare begins waiting for input space
        assertEquals(
            "running",
            h.status(jobId)
                .get("state")
                .getAsString());
        assertEquals(
            X,
            h.source.slot(0)
                .get().item);
        h.tick(CraftJobEngine.MACHINE_SPACE_TIMEOUT_TICKS + 5);
        JsonObject failed = h.status(jobId);
        assertEquals(
            "failed",
            failed.get("state")
                .getAsString());
        assertTrue(
            failed.get("error")
                .getAsString()
                .contains("No input space"));
        // Nothing was withdrawn or partially inserted.
        assertEquals(
            X,
            h.source.slot(0)
                .get().item);
        assertEquals(
            "minecraft:cobblestone",
            machine.slot(0)
                .get().item);
        assertEquals(
            64,
            machine.slot(0)
                .get().count);
        assertNull(
            h.dest.slot(0)
                .get());
    }

    @Test
    public void machineThatNeverStartsTimesOut() throws Exception {
        Harness h = new Harness(machineCatalog(10));
        Fakes.FakeContainer machine = h.addMachine(2);
        h.source.slot(0)
            .set(stack(X, 1));
        String jobId = h.order(Y, 1, "c-dest");
        h.tick(3);
        assertEquals(
            X,
            machine.slot(0)
                .get().item);
        h.tick(CraftJobEngine.MACHINE_START_TIMEOUT_TICKS + 3);
        JsonObject failed = h.status(jobId);
        assertEquals(
            "failed",
            failed.get("state")
                .getAsString());
        String error = failed.get("error")
            .getAsString();
        assertTrue(error.contains("did not start"));
        assertTrue(error.contains("handle=m-machine"));
        assertEquals(
            X,
            machine.slot(0)
                .get().item); // inputs stay in the loaded machine
        assertNull(
            h.source.slot(0)
                .get());
        assertNull(
            h.dest.slot(0)
                .get());
    }

    @Test
    public void machineRunTimeoutFailsWithStateInfo() throws Exception {
        Harness h = new Harness(machineCatalog(10));
        Fakes.FakeContainer machine = h.addMachine(2);
        h.source.slot(0)
            .set(stack(X, 1));
        String jobId = h.order(Y, 1, "c-dest");
        h.tick(3);
        machine.machineState = Fakes.machineState(true, true, "", "stuck");
        h.tick(1); // enters wait-run
        long runTimeout = Math.max(
            CraftJobEngine.MACHINE_MIN_RUN_TIMEOUT_TICKS,
            10 * CraftJobEngine.MACHINE_RUN_TIMEOUT_FACTOR + CraftJobEngine.MACHINE_RUN_TIMEOUT_BASE_TICKS);
        h.tick((int) runTimeout + 5);
        JsonObject failed = h.status(jobId);
        assertEquals(
            "failed",
            failed.get("state")
                .getAsString());
        String error = failed.get("error")
            .getAsString();
        assertTrue(error.contains("run timed out"));
        assertTrue(error.contains("handle=m-machine"));
        assertTrue(error.contains("reason=stuck"));
    }

    @Test
    public void machineFinishedWithoutOutputsTimesOutAndLeavesMachineState() throws Exception {
        Harness h = new Harness(machineCatalog(0));
        Fakes.FakeContainer machine = h.addMachine(2);
        h.source.slot(0)
            .set(stack(X, 1));
        String jobId = h.order(Y, 1, "c-dest");
        h.tick(3);
        machine.machineState = Fakes.machineState(true, true, "", "working");
        h.tick(1);
        machine.machineState = Fakes.machineState(true, false, "recipe error", "idle");
        long runTimeout = Math.max(
            CraftJobEngine.MACHINE_MIN_RUN_TIMEOUT_TICKS,
            0 * CraftJobEngine.MACHINE_RUN_TIMEOUT_FACTOR + CraftJobEngine.MACHINE_RUN_TIMEOUT_BASE_TICKS);
        h.tick((int) runTimeout + 5);
        JsonObject failed = h.status(jobId);
        assertEquals(
            "failed",
            failed.get("state")
                .getAsString());
        String error = failed.get("error")
            .getAsString();
        assertTrue(error.contains("expected outputs are missing"));
        assertTrue(error.contains("error=recipe error"));
        assertEquals(
            X,
            machine.slot(0)
                .get().item);
        assertNull(
            machine.slot(2)
                .get());
    }

    @Test
    public void disappearingMachineFailsJob() throws Exception {
        Harness h = new Harness(machineCatalog(10));
        Fakes.FakeContainer machine = h.addMachine(2);
        h.source.slot(0)
            .set(stack(X, 1));
        String jobId = h.order(Y, 1, "c-dest");
        h.tick(3);
        machine.machineState = Fakes.machineState(true, true, "", "working");
        h.tick(1);
        h.gateway.remove("m-machine");
        h.tick(1);
        JsonObject failed = h.status(jobId);
        assertEquals(
            "failed",
            failed.get("state")
                .getAsString());
        assertTrue(
            failed.get("error")
                .getAsString()
                .contains("disappeared"));
    }

    @Test
    public void machineExtractionTakesOnlyExpectedOutputs() throws Exception {
        Harness h = new Harness(machineCatalog(10));
        Fakes.FakeContainer machine = h.addMachine(2);
        h.source.slot(0)
            .set(stack(X, 1));
        String jobId = h.order(Y, 1, "c-dest");
        h.tick(3);
        machine.machineState = Fakes.machineState(true, true, "", "working");
        h.tick(1);
        machine.machineState = Fakes.machineState(true, false, "", "idle");
        machine.slot(2)
            .set(stack(Y, 2));
        h.tick(1); // extracts one, completes step
        assertNotNull(
            machine.slot(2)
                .get());
        assertEquals(
            1,
            machine.slot(2)
                .get().count);
        h.tick(2);
        assertEquals(
            "done",
            h.status(jobId)
                .get("state")
                .getAsString());
        assertEquals(
            1,
            h.dest.slot(0)
                .get().count);
    }
}
