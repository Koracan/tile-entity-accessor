package com.koracan.tea.ae.craft;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import org.junit.Test;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.koracan.tea.ae.ResourceStack;
import com.koracan.tea.ae.TestLookups;
import com.koracan.tea.model.ErrorCodes;
import com.koracan.tea.model.TeaException;
import com.koracan.tea.rpc.ApiRegistry;
import com.koracan.tea.rpc.RawRpcMethod;
import com.koracan.tea.rpc.RpcException;

public class AeCraftServiceTest {

    private static final String HANDLE = Fakes.HANDLE;
    private static final String HANDLE2 = Fakes.HANDLE2;
    private static final String CPU_ID = Fakes.CPU_ID;

    private static final class Harness {

        final Fakes.FakeCraftAccess access = new Fakes.FakeCraftAccess(HANDLE, HANDLE2);
        final Fakes.RecordingSink sink = new Fakes.RecordingSink();
        final long[] tick = { 100L };
        final AeCraftService service;
        final java.util.Map<String, RawRpcMethod> methods = new java.util.LinkedHashMap<String, RawRpcMethod>();

        Harness() {
            this.service = new AeCraftService(access, sink, () -> tick[0], Fakes.PARSER, TestLookups.permissive());
            new AeCraftApi(service, TestLookups.permissive()).register(new ApiRegistry() {

                @Override
                public void register(String method, RawRpcMethod implementation) {
                    methods.put(method, implementation);
                }
            });
        }

        @SuppressWarnings("unchecked")
        CompletionStage<Object> plan(JsonObject params) {
            return (CompletionStage<Object>) (CompletionStage<?>) invoke("ae.craft.plan", params);
        }

        @SuppressWarnings("unchecked")
        CompletionStage<Object> order(JsonObject params) {
            return (CompletionStage<Object>) (CompletionStage<?>) invoke("ae.craft.order", params);
        }

        JsonObject list(JsonObject params) {
            return (JsonObject) invoke("ae.craft.list", params);
        }

        JsonObject status(JsonObject params) {
            return (JsonObject) invoke("ae.craft.status", params);
        }

        JsonObject cancel(JsonObject params) {
            return (JsonObject) invoke("ae.craft.cancel", params);
        }

        private Object invoke(String method, JsonObject params) {
            try {
                return methods.get(method)
                    .invoke(params, null);
            } catch (RuntimeException e) {
                throw e;
            } catch (Exception e) {
                throw new RuntimeException(e);
            }
        }
    }

    private interface ThrowingAction {

        Object run() throws Exception;
    }

    private static void assertInvalid(ThrowingAction action) {
        try {
            action.run();
            fail("expected RpcException");
        } catch (RpcException e) {
            assertEquals(-32602, e.code);
        } catch (Exception e) {
            throw new AssertionError(e);
        }
    }

    private static Throwable failure(CompletionStage<Object> stage) {
        try {
            stage.toCompletableFuture()
                .get(1, TimeUnit.SECONDS);
            fail("expected exceptional completion");
            return null;
        } catch (ExecutionException e) {
            return e.getCause();
        } catch (Exception e) {
            throw new AssertionError(e);
        }
    }

    private static Throwable syncFailure(ThrowingAction action) {
        try {
            action.run();
            fail("expected exception");
            return null;
        } catch (Throwable t) {
            return t;
        }
    }

    private static JsonObject completeOrder(Harness h, String paramsJson, Fakes.SubmitHandler handler)
        throws Exception {
        h.access.submitHandler = handler;
        CompletionStage<Object> stage = h.order(Fakes.json(paramsJson));
        Fakes.SimulationCall call = h.access.lastSimulation();
        assertNotNull(call);
        call.callback.onSimulationComplete(new CraftPlanResult("sim-job", true, 128L, null, null));
        return (JsonObject) stage.toCompletableFuture()
            .get(1, TimeUnit.SECONDS);
    }

    private static Fakes.SubmitHandler simpleHandler(final String jobId, final CraftCpuInfo cpu,
        final AtomicReference<Fakes.FakeJobHandle> handleRef, final AtomicReference<String> cpuRef,
        final AtomicReference<CraftPlanResult> simRef) {
        return new Fakes.SubmitHandler() {

            @Override
            public CraftSubmission submit(String handle, CraftPlanResult simulation, String cpuHandle,
                CraftJobListener listener) {
                if (cpuRef != null) cpuRef.set(cpuHandle);
                if (simRef != null) simRef.set(simulation);
                Fakes.FakeJobHandle jobHandle = new Fakes.FakeJobHandle(listener);
                jobHandle.progress = new CraftProgress(
                    32L,
                    10L,
                    6L,
                    ResourceStack.item("minecraft:coal", 0, 10, null, "", ""));
                if (handleRef != null) handleRef.set(jobHandle);
                return new CraftSubmission(jobId, cpu, jobHandle);
            }
        };
    }

    @Test
    public void planCompletesAsyncFromSimulationCallback() throws Exception {
        Harness h = new Harness();
        CompletionStage<Object> stage = h.plan(
            Fakes.json(
                "{\"handle\":\"" + HANDLE
                    + "\",\"resource\":{\"kind\":\"item\",\"item\":\"minecraft:coal\",\"count\":99},\"count\":5}"));
        assertEquals(1, h.access.simulations.size());
        Fakes.SimulationCall call = h.access.simulations.get(0);
        assertEquals("payload:minecraft:coal:5", call.target.payload);
        assertEquals(5L, call.target.resource.count);
        CompletableFuture<Object> future = stage.toCompletableFuture();
        assertFalse(future.isDone());

        List<ResourceStack> plan = Arrays.asList(ResourceStack.item("minecraft:planks", 0, 4, null, "", ""));
        call.callback.onSimulationComplete(new CraftPlanResult("sim", true, 256L, null, plan));
        JsonObject result = (JsonObject) future.get(1, TimeUnit.SECONDS);
        assertEquals(
            "minecraft:coal",
            result.getAsJsonObject("resource")
                .get("item")
                .getAsString());
        assertEquals(
            5L,
            result.getAsJsonObject("resource")
                .get("count")
                .getAsLong());
        assertEquals(
            5L,
            result.get("count")
                .getAsLong());
        assertTrue(
            result.get("feasible")
                .getAsBoolean());
        assertEquals(
            256L,
            result.get("bytes")
                .getAsLong());
        assertFalse(result.has("error"));
        JsonArray planArray = result.getAsJsonArray("plan");
        assertEquals(1, planArray.size());
        assertEquals(
            "minecraft:planks",
            planArray.get(0)
                .getAsJsonObject()
                .get("item")
                .getAsString());
        assertTrue(h.sink.events.isEmpty());
    }

    @Test
    public void planReportsInfeasibleSimulationWithError() throws Exception {
        Harness h = new Harness();
        CompletionStage<Object> stage = h.plan(
            Fakes.json(
                "{\"handle\":\"" + HANDLE
                    + "\",\"resource\":{\"kind\":\"item\",\"item\":\"minecraft:coal\"},\"count\":2}"));
        h.access.lastSimulation().callback
            .onSimulationComplete(new CraftPlanResult("sim", false, 64L, "missing ingredients", null));
        JsonObject result = (JsonObject) stage.toCompletableFuture()
            .get(1, TimeUnit.SECONDS);
        assertFalse(
            result.get("feasible")
                .getAsBoolean());
        assertEquals(
            64L,
            result.get("bytes")
                .getAsLong());
        assertEquals(
            "missing ingredients",
            result.get("error")
                .getAsString());
        assertFalse(result.has("plan"));
        assertTrue(h.sink.events.isEmpty());
    }

    @Test
    public void planAndOrderValidateParametersAndParseErrors() {
        final Harness h = new Harness();
        assertInvalid(new ThrowingAction() {

            @Override
            public Object run() {
                return h.plan(Fakes.json("{}"));
            }
        });
        assertInvalid(new ThrowingAction() {

            @Override
            public Object run() {
                return h.plan(Fakes.json("{\"handle\":\"\"}"));
            }
        });
        assertInvalid(new ThrowingAction() {

            @Override
            public Object run() {
                return h.plan(
                    Fakes.json("{\"handle\":\"" + HANDLE + "\",\"resource\":{\"kind\":\"item\",\"item\":\"a\"}}"));
            }
        });
        assertInvalid(new ThrowingAction() {

            @Override
            public Object run() {
                return h.plan(
                    Fakes.json(
                        "{\"handle\":\"" + HANDLE + "\",\"resource\":{\"kind\":\"item\",\"item\":\"a\"},\"count\":0}"));
            }
        });
        assertInvalid(new ThrowingAction() {

            @Override
            public Object run() {
                return h.plan(
                    Fakes.json(
                        "{\"handle\":\"" + HANDLE
                            + "\",\"resource\":{\"kind\":\"item\",\"item\":\"a\"},\"count\":-3}"));
            }
        });
        assertInvalid(new ThrowingAction() {

            @Override
            public Object run() {
                return h.plan(
                    Fakes.json(
                        "{\"handle\":\"" + HANDLE
                            + "\",\"resource\":{\"kind\":\"item\",\"item\":\"a\"},\"count\":\"5\"}"));
            }
        });
        assertInvalid(new ThrowingAction() {

            @Override
            public Object run() {
                return h.plan(Fakes.json("{\"handle\":\"" + HANDLE + "\",\"resource\":5,\"count\":1}"));
            }
        });
        assertInvalid(new ThrowingAction() {

            @Override
            public Object run() {
                return h.order(
                    Fakes.json(
                        "{\"handle\":\"" + HANDLE
                            + "\",\"resource\":{\"kind\":\"item\",\"item\":\"a\"},\"count\":1,\"cpu\":\"\"}"));
            }
        });
        assertInvalid(new ThrowingAction() {

            @Override
            public Object run() {
                return h.order(
                    Fakes.json(
                        "{\"handle\":\"" + HANDLE
                            + "\",\"resource\":{\"kind\":\"item\",\"item\":\"a\"},\"count\":1,\"cpu\":5}"));
            }
        });

        Throwable unknown = syncFailure(new ThrowingAction() {

            @Override
            public Object run() {
                return h.plan(
                    Fakes.json(
                        "{\"handle\":\"n-ffffffffffffffff\",\"resource\":{\"kind\":\"item\",\"item\":\"a\"},\"count\":1}"));
            }
        });
        assertTrue(unknown instanceof TeaException);
        assertEquals(ErrorCodes.UNKNOWN_HANDLE, ((TeaException) unknown).code);
    }

    @Test
    public void orderSubmitsFeasibleJobPublishesRunningEventAndTracksStatus() throws Exception {
        Harness h = new Harness();
        final AtomicReference<Fakes.FakeJobHandle> handleRef = new AtomicReference<Fakes.FakeJobHandle>();
        final AtomicReference<String> cpuRef = new AtomicReference<String>();
        final AtomicReference<CraftPlanResult> simRef = new AtomicReference<CraftPlanResult>();
        CompletionStage<Object> stage = h.order(
            Fakes.json(
                "{\"handle\":\"" + HANDLE
                    + "\",\"resource\":{\"kind\":\"item\",\"item\":\"minecraft:coal\"},\"count\":10,\"cpu\":\""
                    + CPU_ID
                    + "\"}"));
        h.access.submitHandler = simpleHandler("job-abc", Fakes.CPU, handleRef, cpuRef, simRef);
        h.access.lastSimulation().callback.onSimulationComplete(new CraftPlanResult("sim-job", true, 128L, null, null));
        JsonObject out = (JsonObject) stage.toCompletableFuture()
            .get(1, TimeUnit.SECONDS);
        assertEquals(
            "job-abc",
            out.get("jobId")
                .getAsString());
        assertEquals(
            CPU_ID,
            out.getAsJsonObject("cpu")
                .get("id")
                .getAsString());
        assertEquals(
            "Main CPU",
            out.getAsJsonObject("cpu")
                .get("name")
                .getAsString());
        assertEquals(
            "minecraft:coal",
            out.getAsJsonObject("resource")
                .get("item")
                .getAsString());
        assertEquals(
            10L,
            out.get("count")
                .getAsLong());
        assertEquals(CPU_ID, cpuRef.get());
        assertEquals("sim-job", simRef.get().job);

        assertEquals(1, h.sink.events.size());
        Fakes.EventRecord running = h.sink.events.get(0);
        assertEquals("ae.craft.state", running.type);
        assertEquals(Arrays.asList(HANDLE), running.handles);
        assertEquals(
            "job-abc",
            running.data.get("jobId")
                .getAsString());
        assertEquals(
            HANDLE,
            running.data.get("handle")
                .getAsString());
        assertEquals(
            "running",
            running.data.get("state")
                .getAsString());
        assertEquals(
            10L,
            running.data.get("count")
                .getAsLong());
        assertEquals(
            "minecraft:coal",
            running.data.getAsJsonObject("resource")
                .get("item")
                .getAsString());
        assertEquals(
            CPU_ID,
            running.data.getAsJsonObject("cpu")
                .get("id")
                .getAsString());
        assertFalse(running.data.has("error"));

        JsonObject status = h.status(Fakes.json("{\"jobId\":\"job-abc\"}"));
        assertEquals(
            "running",
            status.get("state")
                .getAsString());
        assertEquals(
            HANDLE,
            status.get("handle")
                .getAsString());
        assertEquals(
            100L,
            status.get("startedTick")
                .getAsLong());
        assertEquals(
            32L,
            status.getAsJsonObject("progress")
                .get("usedBytes")
                .getAsLong());
        assertEquals(
            10L,
            status.getAsJsonObject("progress")
                .get("startCount")
                .getAsLong());
        assertEquals(
            6L,
            status.getAsJsonObject("progress")
                .get("remainingCount")
                .getAsLong());
        assertEquals(
            "minecraft:coal",
            status.getAsJsonObject("progress")
                .getAsJsonObject("finalOutput")
                .get("item")
                .getAsString());
        assertEquals(
            CPU_ID,
            status.getAsJsonObject("cpu")
                .get("id")
                .getAsString());

        Fakes.FakeJobHandle handle = handleRef.get();
        handle.complete();
        assertEquals(2, h.sink.events.size());
        Fakes.EventRecord done = h.sink.events.get(1);
        assertEquals(
            "done",
            done.data.get("state")
                .getAsString());
        assertEquals(
            "job-abc",
            done.data.get("jobId")
                .getAsString());
        assertFalse(done.data.has("error"));
        JsonObject doneStatus = h.status(Fakes.json("{\"jobId\":\"job-abc\"}"));
        assertEquals(
            "done",
            doneStatus.get("state")
                .getAsString());
        h.service.onTick();
        assertEquals(2, h.sink.events.size());
    }

    @Test
    public void orderOmitsCpuParamAndStillReportsChosenCpu() throws Exception {
        Harness h = new Harness();
        final AtomicReference<String> cpuRef = new AtomicReference<String>("unset");
        JsonObject out = completeOrder(
            h,
            "{\"handle\":\"" + HANDLE + "\",\"resource\":{\"kind\":\"item\",\"item\":\"minecraft:coal\"},\"count\":3}",
            simpleHandler("job-no-cpu", Fakes.CPU, null, cpuRef, null));
        assertEquals(null, cpuRef.get());
        assertEquals(
            CPU_ID,
            out.getAsJsonObject("cpu")
                .get("id")
                .getAsString());
        assertEquals(
            3L,
            out.get("count")
                .getAsLong());
    }

    @Test
    public void orderInfeasibleFailsWithCraftFailedAndNoJob() throws Exception {
        Harness h = new Harness();
        CompletionStage<Object> stage = h.order(
            Fakes.json(
                "{\"handle\":\"" + HANDLE
                    + "\",\"resource\":{\"kind\":\"item\",\"item\":\"minecraft:coal\"},\"count\":2}"));
        h.access.lastSimulation().callback
            .onSimulationComplete(new CraftPlanResult("sim", false, 0L, "missing ingredients", null));
        Throwable cause = failure(stage);
        assertTrue(cause instanceof RpcException);
        assertEquals(ErrorCodes.CRAFT_FAILED, ((RpcException) cause).code);
        assertEquals("missing ingredients", cause.getMessage());
        assertTrue(h.sink.events.isEmpty());
        Throwable unknown = syncFailure(new ThrowingAction() {

            @Override
            public Object run() {
                return h.status(Fakes.json("{\"jobId\":\"job-missing\"}"));
            }
        });
        assertTrue(unknown instanceof RpcException);
        assertEquals(ErrorCodes.NOT_FOUND, ((RpcException) unknown).code);
    }

    @Test
    public void orderSubmitErrorsCompleteExceptionally() {
        final Harness h = new Harness();
        CompletionStage<Object> stage = h.order(
            Fakes.json(
                "{\"handle\":\"" + HANDLE
                    + "\",\"resource\":{\"kind\":\"item\",\"item\":\"minecraft:coal\"},\"count\":2}"));
        h.access.submitHandler = new Fakes.SubmitHandler() {

            @Override
            public CraftSubmission submit(String handle, CraftPlanResult simulation, String cpuHandle,
                CraftJobListener listener) {
                throw new TeaException(ErrorCodes.UNKNOWN_HANDLE, "Unknown crafting CPU handle: k-dead");
            }
        };
        h.access.lastSimulation().callback.onSimulationComplete(new CraftPlanResult("sim", true, 16L, null, null));
        Throwable unknownCpu = failure(stage);
        assertTrue(unknownCpu instanceof TeaException);
        assertEquals(ErrorCodes.UNKNOWN_HANDLE, ((TeaException) unknownCpu).code);
        assertTrue(h.sink.events.isEmpty());

        final Harness h2 = new Harness();
        CompletionStage<Object> stage2 = h2.order(
            Fakes.json(
                "{\"handle\":\"" + HANDLE
                    + "\",\"resource\":{\"kind\":\"item\",\"item\":\"minecraft:coal\"},\"count\":2}"));
        h2.access.submitHandler = new Fakes.SubmitHandler() {

            @Override
            public CraftSubmission submit(String handle, CraftPlanResult simulation, String cpuHandle,
                CraftJobListener listener) {
                throw new TeaException(ErrorCodes.BAD_STATE, "No eligible crafting CPU accepted the job");
            }
        };
        h2.access.lastSimulation().callback.onSimulationComplete(new CraftPlanResult("sim", true, 16L, null, null));
        Throwable noCpu = failure(stage2);
        assertTrue(noCpu instanceof TeaException);
        assertEquals(ErrorCodes.BAD_STATE, ((TeaException) noCpu).code);
        assertTrue(h2.sink.events.isEmpty());
    }

    @Test
    public void cancelRunningJobTransitionsThroughCallbackOnce() throws Exception {
        Harness h = new Harness();
        final AtomicReference<Fakes.FakeJobHandle> handleRef = new AtomicReference<Fakes.FakeJobHandle>();
        completeOrder(
            h,
            "{\"handle\":\"" + HANDLE + "\",\"resource\":{\"kind\":\"item\",\"item\":\"minecraft:coal\"},\"count\":2}",
            simpleHandler("job-cancel", Fakes.CPU, handleRef, null, null));
        assertEquals(1, h.sink.events.size());
        Fakes.FakeJobHandle handle = handleRef.get();

        JsonObject first = h.cancel(Fakes.json("{\"jobId\":\"job-cancel\"}"));
        assertTrue(
            first.get("cancelled")
                .getAsBoolean());
        assertEquals(1, handle.cancelCalls);
        assertTrue(handle.isCancelled());
        assertEquals(2, h.sink.events.size());
        Fakes.EventRecord cancelled = h.sink.events.get(1);
        assertEquals(
            "cancelled",
            cancelled.data.get("state")
                .getAsString());
        assertEquals(
            "job-cancel",
            cancelled.data.get("jobId")
                .getAsString());
        assertFalse(cancelled.data.has("error"));
        assertEquals(
            "cancelled",
            h.status(Fakes.json("{\"jobId\":\"job-cancel\"}"))
                .get("state")
                .getAsString());

        JsonObject second = h.cancel(Fakes.json("{\"jobId\":\"job-cancel\"}"));
        assertFalse(
            second.get("cancelled")
                .getAsBoolean());
        assertEquals(1, handle.cancelCalls);
        assertEquals(2, h.sink.events.size());
    }

    @Test
    public void cancelFallsBackWhenLinkDoesNotNotify() throws Exception {
        Harness h = new Harness();
        final AtomicReference<Fakes.FakeJobHandle> handleRef = new AtomicReference<Fakes.FakeJobHandle>();
        completeOrder(
            h,
            "{\"handle\":\"" + HANDLE + "\",\"resource\":{\"kind\":\"item\",\"item\":\"minecraft:coal\"},\"count\":2}",
            simpleHandler("job-cancel2", Fakes.CPU, handleRef, null, null));
        Fakes.FakeJobHandle handle = handleRef.get();
        handle.cancelNotifies = false;
        JsonObject result = h.cancel(Fakes.json("{\"jobId\":\"job-cancel2\"}"));
        assertTrue(
            result.get("cancelled")
                .getAsBoolean());
        assertEquals(1, handle.cancelCalls);
        assertEquals(2, h.sink.events.size());
        assertEquals(
            "cancelled",
            h.sink.events.get(1).data.get("state")
                .getAsString());
        assertEquals(
            "cancelled",
            h.status(Fakes.json("{\"jobId\":\"job-cancel2\"}"))
                .get("state")
                .getAsString());
    }

    @Test
    public void cancellingFinishedJobReturnsFalse() throws Exception {
        Harness h = new Harness();
        final AtomicReference<Fakes.FakeJobHandle> handleRef = new AtomicReference<Fakes.FakeJobHandle>();
        completeOrder(
            h,
            "{\"handle\":\"" + HANDLE + "\",\"resource\":{\"kind\":\"item\",\"item\":\"minecraft:coal\"},\"count\":2}",
            simpleHandler("job-done", Fakes.CPU, handleRef, null, null));
        Fakes.FakeJobHandle handle = handleRef.get();
        handle.complete();
        assertEquals(2, h.sink.events.size());
        JsonObject result = h.cancel(Fakes.json("{\"jobId\":\"job-done\"}"));
        assertFalse(
            result.get("cancelled")
                .getAsBoolean());
        assertEquals(0, handle.cancelCalls);
        assertEquals(2, h.sink.events.size());
    }

    @Test
    public void statusAndTickDetectLinkStateWithoutCallback() throws Exception {
        Harness h = new Harness();
        final AtomicReference<Fakes.FakeJobHandle> handleRef = new AtomicReference<Fakes.FakeJobHandle>();
        completeOrder(
            h,
            "{\"handle\":\"" + HANDLE + "\",\"resource\":{\"kind\":\"item\",\"item\":\"minecraft:coal\"},\"count\":2}",
            simpleHandler("job-silent", Fakes.CPU, handleRef, null, null));
        Fakes.FakeJobHandle handle = handleRef.get();
        handle.completeSilently();
        JsonObject status = h.status(Fakes.json("{\"jobId\":\"job-silent\"}"));
        assertEquals(
            "done",
            status.get("state")
                .getAsString());
        assertEquals(2, h.sink.events.size());
        h.status(Fakes.json("{\"jobId\":\"job-silent\"}"));
        assertEquals(2, h.sink.events.size());

        final Harness h2 = new Harness();
        final AtomicReference<Fakes.FakeJobHandle> handleRef2 = new AtomicReference<Fakes.FakeJobHandle>();
        completeOrder(
            h2,
            "{\"handle\":\"" + HANDLE + "\",\"resource\":{\"kind\":\"item\",\"item\":\"minecraft:coal\"},\"count\":2}",
            simpleHandler("job-tick", Fakes.CPU, handleRef2, null, null));
        handleRef2.get()
            .cancelSilently();
        h2.service.onTick();
        assertEquals(2, h2.sink.events.size());
        assertEquals(
            "cancelled",
            h2.sink.events.get(1).data.get("state")
                .getAsString());
        h2.service.onTick();
        assertEquals(2, h2.sink.events.size());
        assertEquals(
            "cancelled",
            h2.status(Fakes.json("{\"jobId\":\"job-tick\"}"))
                .get("state")
                .getAsString());
    }

    @Test
    public void markFailedTransitionsAndPublishesError() throws Exception {
        Harness h = new Harness();
        final AtomicReference<Fakes.FakeJobHandle> handleRef = new AtomicReference<Fakes.FakeJobHandle>();
        completeOrder(
            h,
            "{\"handle\":\"" + HANDLE + "\",\"resource\":{\"kind\":\"item\",\"item\":\"minecraft:coal\"},\"count\":2}",
            simpleHandler("job-fail", Fakes.CPU, handleRef, null, null));
        assertTrue(h.service.markFailed("job-fail", "boom"));
        assertFalse(h.service.markFailed("job-fail", "again"));
        assertEquals(2, h.sink.events.size());
        Fakes.EventRecord failed = h.sink.events.get(1);
        assertEquals(
            "failed",
            failed.data.get("state")
                .getAsString());
        assertEquals(
            "boom",
            failed.data.get("error")
                .getAsString());
        JsonObject status = h.status(Fakes.json("{\"jobId\":\"job-fail\"}"));
        assertEquals(
            "failed",
            status.get("state")
                .getAsString());
        assertEquals(
            "boom",
            status.get("error")
                .getAsString());
        assertFalse(
            h.cancel(Fakes.json("{\"jobId\":\"job-fail\"}"))
                .get("cancelled")
                .getAsBoolean());
        assertEquals(2, h.sink.events.size());
    }

    @Test
    public void listSortsCpusRendersOptionalFieldsAndFiltersJobsByNetwork() throws Exception {
        Harness h = new Harness();
        CraftCpuInfo cpuA = new CraftCpuInfo(
            "k-0000000000000001",
            "Alpha",
            false,
            1,
            1024L,
            null,
            null,
            null,
            null,
            null,
            null);
        CraftCpuInfo cpuB = new CraftCpuInfo(
            "k-ffffffffffffffff",
            "Beta",
            true,
            8,
            16384L,
            Long.valueOf(2048L),
            Long.valueOf(64L),
            Long.valueOf(32L),
            ResourceStack.item("minecraft:diamond", 0, 64, null, "", ""),
            Long.valueOf(77L),
            "ONLY_NONPLAYER");
        h.access.cpus.add(cpuB);
        h.access.cpus.add(cpuA);

        final List<Fakes.FakeJobHandle> handles = new ArrayList<Fakes.FakeJobHandle>();
        h.access.submitHandler = new Fakes.SubmitHandler() {

            @Override
            public CraftSubmission submit(String handle, CraftPlanResult simulation, String cpuHandle,
                CraftJobListener listener) {
                String jobId = HANDLE.equals(handle) ? "job-1" : "job-2";
                CraftCpuInfo cpu = HANDLE.equals(handle) ? Fakes.CPU : cpuA;
                Fakes.FakeJobHandle hnd = new Fakes.FakeJobHandle(listener);
                handles.add(hnd);
                return new CraftSubmission(jobId, cpu, hnd);
            }
        };
        CompletionStage<Object> stage1 = h.order(
            Fakes.json(
                "{\"handle\":\"" + HANDLE
                    + "\",\"resource\":{\"kind\":\"item\",\"item\":\"minecraft:coal\"},\"count\":1}"));
        h.access.lastSimulation().callback.onSimulationComplete(new CraftPlanResult("s1", true, 8L, null, null));
        stage1.toCompletableFuture()
            .get(1, TimeUnit.SECONDS);
        CompletionStage<Object> stage2 = h.order(
            Fakes.json(
                "{\"handle\":\"" + HANDLE2
                    + "\",\"resource\":{\"kind\":\"item\",\"item\":\"minecraft:coal\"},\"count\":2}"));
        h.access.lastSimulation().callback.onSimulationComplete(new CraftPlanResult("s2", true, 8L, null, null));
        stage2.toCompletableFuture()
            .get(1, TimeUnit.SECONDS);

        JsonObject list = h.list(Fakes.json("{\"handle\":\"" + HANDLE + "\"}"));
        JsonArray cpus = list.getAsJsonArray("cpus");
        assertEquals(2, cpus.size());
        JsonObject first = cpus.get(0)
            .getAsJsonObject();
        assertEquals(
            "k-0000000000000001",
            first.get("id")
                .getAsString());
        assertEquals(
            "Alpha",
            first.get("name")
                .getAsString());
        assertFalse(
            first.get("busy")
                .getAsBoolean());
        assertEquals(
            1,
            first.get("coProcessors")
                .getAsInt());
        assertEquals(
            1024L,
            first.get("availableBytes")
                .getAsLong());
        assertFalse(first.has("usedBytes"));
        assertFalse(first.has("startCount"));
        assertFalse(first.has("remainingCount"));
        assertFalse(first.has("finalOutput"));
        assertFalse(first.has("elapsedTicks"));
        assertFalse(first.has("craftingAllow"));
        JsonObject second = cpus.get(1)
            .getAsJsonObject();
        assertEquals(
            "k-ffffffffffffffff",
            second.get("id")
                .getAsString());
        assertTrue(
            second.get("busy")
                .getAsBoolean());
        assertEquals(
            2048L,
            second.get("usedBytes")
                .getAsLong());
        assertEquals(
            64L,
            second.get("startCount")
                .getAsLong());
        assertEquals(
            32L,
            second.get("remainingCount")
                .getAsLong());
        assertEquals(
            77L,
            second.get("elapsedTicks")
                .getAsLong());
        assertEquals(
            "ONLY_NONPLAYER",
            second.get("craftingAllow")
                .getAsString());
        assertEquals(
            "minecraft:diamond",
            second.getAsJsonObject("finalOutput")
                .get("item")
                .getAsString());

        JsonArray jobs = list.getAsJsonArray("jobs");
        assertEquals(1, jobs.size());
        assertEquals(
            "job-1",
            jobs.get(0)
                .getAsJsonObject()
                .get("jobId")
                .getAsString());
        JsonObject list2 = h.list(Fakes.json("{\"handle\":\"" + HANDLE2 + "\"}"));
        assertEquals(
            1,
            list2.getAsJsonArray("jobs")
                .size());
        assertEquals(
            "job-2",
            list2.getAsJsonArray("jobs")
                .get(0)
                .getAsJsonObject()
                .get("jobId")
                .getAsString());

        Throwable unknown = syncFailure(new ThrowingAction() {

            @Override
            public Object run() {
                return h.list(Fakes.json("{\"handle\":\"n-ffffffffffffffff\"}"));
            }
        });
        assertTrue(unknown instanceof TeaException);
        assertEquals(ErrorCodes.UNKNOWN_HANDLE, ((TeaException) unknown).code);
    }

    @Test
    public void statusCancelAndListValidateParamsAndUnknownJobs() {
        final Harness h = new Harness();
        assertInvalid(new ThrowingAction() {

            @Override
            public Object run() {
                return h.list(Fakes.json("{}"));
            }
        });
        assertInvalid(new ThrowingAction() {

            @Override
            public Object run() {
                return h.status(Fakes.json("{}"));
            }
        });
        assertInvalid(new ThrowingAction() {

            @Override
            public Object run() {
                return h.status(Fakes.json("{\"jobId\":\"\"}"));
            }
        });
        assertInvalid(new ThrowingAction() {

            @Override
            public Object run() {
                return h.cancel(Fakes.json("{}"));
            }
        });
        Throwable statusUnknown = syncFailure(new ThrowingAction() {

            @Override
            public Object run() {
                return h.status(Fakes.json("{\"jobId\":\"missing\"}"));
            }
        });
        assertTrue(statusUnknown instanceof RpcException);
        assertEquals(ErrorCodes.NOT_FOUND, ((RpcException) statusUnknown).code);
        Throwable cancelUnknown = syncFailure(new ThrowingAction() {

            @Override
            public Object run() {
                return h.cancel(Fakes.json("{\"jobId\":\"missing\"}"));
            }
        });
        assertTrue(cancelUnknown instanceof RpcException);
        assertEquals(ErrorCodes.NOT_FOUND, ((RpcException) cancelUnknown).code);
    }
}
