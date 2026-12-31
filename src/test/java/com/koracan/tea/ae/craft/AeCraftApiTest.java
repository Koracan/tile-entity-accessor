package com.koracan.tea.ae.craft;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import org.junit.Test;

import com.google.gson.JsonObject;
import com.koracan.tea.ae.TestLookups;
import com.koracan.tea.model.ErrorCodes;
import com.koracan.tea.rpc.ApiRegistry;
import com.koracan.tea.rpc.RawRpcMethod;
import com.koracan.tea.rpc.RpcException;

public class AeCraftApiTest {

    private static final class Fixture {

        final Fakes.FakeCraftAccess access = new Fakes.FakeCraftAccess(Fakes.HANDLE);
        final Fakes.RecordingSink sink = new Fakes.RecordingSink();
        final long[] tick = { 7L };
        final AeCraftService service = new AeCraftService(access, sink, () -> tick[0], Fakes.PARSER);
        final AeCraftApi api = new AeCraftApi(service, TestLookups.permissive());
        final Map<String, RawRpcMethod> methods = new LinkedHashMap<String, RawRpcMethod>();

        Fixture() {
            api.register(new ApiRegistry() {

                @Override
                public void register(String method, RawRpcMethod implementation) {
                    methods.put(method, implementation);
                }
            });
        }
    }

    @Test
    public void registersExactlyTheCraftMethods() {
        Fixture f = new Fixture();
        assertEquals(5, f.methods.size());
        assertTrue(f.methods.containsKey("ae.craft.plan"));
        assertTrue(f.methods.containsKey("ae.craft.order"));
        assertTrue(f.methods.containsKey("ae.craft.list"));
        assertTrue(f.methods.containsKey("ae.craft.status"));
        assertTrue(f.methods.containsKey("ae.craft.cancel"));
    }

    @Test
    public void methodsDelegateToServiceIncludingAsyncPlanAndOrder() throws Exception {
        Fixture f = new Fixture();
        JsonObject list = (JsonObject) f.methods.get("ae.craft.list")
            .invoke(Fakes.json("{\"handle\":\"" + Fakes.HANDLE + "\"}"), null);
        assertEquals(
            0,
            list.getAsJsonArray("cpus")
                .size());
        assertEquals(
            0,
            list.getAsJsonArray("jobs")
                .size());

        Object planStage = f.methods.get("ae.craft.plan")
            .invoke(
                Fakes.json(
                    "{\"handle\":\"" + Fakes.HANDLE
                        + "\",\"resource\":{\"kind\":\"item\",\"item\":\"minecraft:coal\"},\"count\":4}"),
                null);
        assertTrue(planStage instanceof CompletionStage);
        f.access.lastSimulation().callback.onSimulationComplete(new CraftPlanResult("sim", true, 32L, null, null));
        JsonObject planResult = (JsonObject) ((CompletionStage<?>) planStage).toCompletableFuture()
            .get(1, TimeUnit.SECONDS);
        assertTrue(
            planResult.get("feasible")
                .getAsBoolean());
        assertEquals(
            4L,
            planResult.get("count")
                .getAsLong());

        final AtomicReference<Fakes.FakeJobHandle> handleRef = new AtomicReference<Fakes.FakeJobHandle>();
        f.access.submitHandler = new Fakes.SubmitHandler() {

            @Override
            public CraftSubmission submit(String handle, CraftPlanResult simulation, String cpuHandle,
                CraftJobListener listener) {
                Fakes.FakeJobHandle jobHandle = new Fakes.FakeJobHandle(listener);
                handleRef.set(jobHandle);
                return new CraftSubmission("job-api", Fakes.CPU, jobHandle);
            }
        };
        Object orderStage = f.methods.get("ae.craft.order")
            .invoke(
                Fakes.json(
                    "{\"handle\":\"" + Fakes.HANDLE
                        + "\",\"resource\":{\"kind\":\"item\",\"item\":\"minecraft:coal\"},\"count\":2}"),
                null);
        f.access.lastSimulation().callback.onSimulationComplete(new CraftPlanResult("sim", true, 16L, null, null));
        JsonObject orderResult = (JsonObject) ((CompletionStage<?>) orderStage).toCompletableFuture()
            .get(1, TimeUnit.SECONDS);
        assertEquals(
            "job-api",
            orderResult.get("jobId")
                .getAsString());
        assertEquals(1, f.sink.events.size());

        JsonObject status = (JsonObject) f.methods.get("ae.craft.status")
            .invoke(Fakes.json("{\"jobId\":\"job-api\"}"), null);
        assertEquals(
            "running",
            status.get("state")
                .getAsString());
        JsonObject cancel = (JsonObject) f.methods.get("ae.craft.cancel")
            .invoke(Fakes.json("{\"jobId\":\"job-api\"}"), null);
        assertTrue(
            cancel.get("cancelled")
                .getAsBoolean());
        assertTrue(
            handleRef.get()
                .isCancelled());
        assertEquals(
            "cancelled",
            ((JsonObject) f.methods.get("ae.craft.status")
                .invoke(Fakes.json("{\"jobId\":\"job-api\"}"), null)).get("state")
                    .getAsString());
        f.api.onTick();
        assertEquals(2, f.sink.events.size());

        try {
            f.methods.get("ae.craft.status")
                .invoke(Fakes.json("{\"jobId\":\"nope\"}"), null);
            fail("expected RpcException");
        } catch (RpcException e) {
            assertEquals(ErrorCodes.NOT_FOUND, e.code);
        }
        assertFalse(f.sink.events.isEmpty());
    }

    @Test
    public void nullServiceIsRejected() {
        try {
            new AeCraftApi((AeCraftService) null);
            fail("expected IllegalArgumentException");
        } catch (IllegalArgumentException expected) {
            // expected
        }
    }
}
