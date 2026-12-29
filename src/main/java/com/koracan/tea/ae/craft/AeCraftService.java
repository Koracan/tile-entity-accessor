package com.koracan.tea.ae.craft;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.LongSupplier;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.koracan.tea.core.JsonParams;
import com.koracan.tea.model.ErrorCodes;
import com.koracan.tea.model.EventSink;
import com.koracan.tea.model.TeaException;
import com.koracan.tea.rpc.RpcException;

/**
 * Feature service for AE crafting: plan, order, list, status, cancel and {@code ae.craft.state} events. Pure logic
 * over {@link AeCraftAccess} so the job state machine is testable without a live AE network.
 */
public final class AeCraftService {

    public static final String EVENT_CRAFT_STATE = "ae.craft.state";

    private final AeCraftAccess access;
    private final EventSink events;
    private final LongSupplier gameTime;
    private final CraftTargetParser targetParser;
    private final Map<String, JobRecord> jobs = new LinkedHashMap<String, JobRecord>();

    public AeCraftService(AeCraftAccess access, EventSink events, LongSupplier gameTime) {
        this(access, events, gameTime, AeCraftTargets.DEFAULT);
    }

    public AeCraftService(AeCraftAccess access, EventSink events, LongSupplier gameTime,
        CraftTargetParser targetParser) {
        if (access == null) throw new IllegalArgumentException("access must not be null");
        if (events == null) throw new IllegalArgumentException("events must not be null");
        if (gameTime == null) throw new IllegalArgumentException("gameTime must not be null");
        if (targetParser == null) throw new IllegalArgumentException("targetParser must not be null");
        this.access = access;
        this.events = events;
        this.gameTime = gameTime;
        this.targetParser = targetParser;
    }

    // ---------------------------------------------------------------------
    // RPC methods
    // ---------------------------------------------------------------------

    public CompletionStage<Object> plan(JsonObject params) {
        final Request request = parseRequest(params, false);
        final CompletableFuture<Object> future = new CompletableFuture<Object>();
        access.beginSimulation(request.handle, request.target, new CraftSimulationCallback() {

            @Override
            public void onSimulationComplete(CraftPlanResult result) {
                try {
                    future.complete(planResponse(request, result));
                } catch (RuntimeException e) {
                    future.completeExceptionally(e);
                }
            }
        });
        return future;
    }

    public CompletionStage<Object> order(JsonObject params) {
        final Request request = parseRequest(params, true);
        final CompletableFuture<Object> future = new CompletableFuture<Object>();
        access.beginSimulation(request.handle, request.target, new CraftSimulationCallback() {

            @Override
            public void onSimulationComplete(CraftPlanResult result) {
                try {
                    submitOrder(request, result, future);
                } catch (RuntimeException e) {
                    future.completeExceptionally(e);
                }
            }
        });
        return future;
    }

    public JsonObject list(JsonObject params) {
        JsonObject p = params == null ? new JsonObject() : params;
        String handle = JsonParams.requireNonEmptyString(p, "handle", "handle");
        List<CraftCpuInfo> cpus = access.cpus(handle);
        List<CraftCpuInfo> sorted = new ArrayList<CraftCpuInfo>();
        if (cpus != null) {
            for (CraftCpuInfo cpu : cpus) {
                if (cpu != null) sorted.add(cpu);
            }
        }
        Collections.sort(sorted, CPU_ORDER);
        JsonArray cpuArray = new JsonArray();
        for (CraftCpuInfo cpu : sorted) {
            cpuArray.add(cpu.toJson());
        }
        JsonArray jobArray = new JsonArray();
        for (JobRecord rec : new ArrayList<JobRecord>(jobs.values())) {
            if (!rec.networkHandle.equals(handle)) continue;
            syncJob(rec);
            jobArray.add(renderJobView(rec));
        }
        JsonObject out = new JsonObject();
        out.add("cpus", cpuArray);
        out.add("jobs", jobArray);
        return out;
    }

    public JsonObject status(JsonObject params) {
        JsonObject p = params == null ? new JsonObject() : params;
        String jobId = JsonParams.requireNonEmptyString(p, "jobId", "jobId");
        JobRecord rec = jobs.get(jobId);
        if (rec == null) throw new RpcException(ErrorCodes.NOT_FOUND, "Unknown craft job: " + jobId);
        syncJob(rec);
        return renderJobView(rec);
    }

    public JsonObject cancel(JsonObject params) {
        JsonObject p = params == null ? new JsonObject() : params;
        String jobId = JsonParams.requireNonEmptyString(p, "jobId", "jobId");
        JobRecord rec = jobs.get(jobId);
        if (rec == null) throw new RpcException(ErrorCodes.NOT_FOUND, "Unknown craft job: " + jobId);
        boolean cancelled = false;
        if (rec.state == CraftJobState.RUNNING) {
            try {
                rec.handle.cancel();
            } catch (RuntimeException ignored) {
                // Fall through to the link state check below.
            }
            syncJob(rec);
            if (rec.state == CraftJobState.RUNNING) {
                // The link accepted the cancellation even though AE did not deliver a requester callback yet.
                transition(rec, CraftJobState.CANCELLED, null);
            }
            cancelled = rec.state == CraftJobState.CANCELLED;
        }
        JsonObject out = new JsonObject();
        out.addProperty("cancelled", cancelled);
        return out;
    }

    /** Per-tick hook: refreshes link state and progress of running jobs (wired by the lead as a tick task). */
    public void onTick() {
        if (jobs.isEmpty()) return;
        for (JobRecord rec : new ArrayList<JobRecord>(jobs.values())) {
            if (rec.state == CraftJobState.RUNNING) syncJob(rec);
        }
    }

    /** Marks a running job as failed. Not exposed as RPC; reserved for internal terminal failures. */
    boolean markFailed(String jobId, String error) {
        JobRecord rec = jobs.get(jobId);
        if (rec == null) return false;
        String message = error == null || error.isEmpty() ? "crafting job failed" : error;
        return transition(rec, CraftJobState.FAILED, message);
    }

    // ---------------------------------------------------------------------
    // Request parsing / order submission
    // ---------------------------------------------------------------------

    private Request parseRequest(JsonObject params, boolean withCpu) {
        JsonObject p = params == null ? new JsonObject() : params;
        String handle = JsonParams.requireNonEmptyString(p, "handle", "handle");
        long count = JsonParams.requireLong(p, "count", "count");
        if (count <= 0) throw JsonParams.invalid("parameter 'count' must be a positive integer");
        String cpu = null;
        if (withCpu) {
            cpu = JsonParams.optionalString(p, "cpu", "cpu");
            if (cpu != null && cpu.isEmpty()) {
                throw JsonParams.invalid("parameter 'cpu' must not be empty");
            }
        }
        JsonObject resourceSpec = JsonParams.requireObject(p, "resource", "resource");
        CraftTarget target = targetParser.parse(resourceSpec, count);
        if (target == null) throw JsonParams.invalid("parameter 'resource' could not be parsed");
        return new Request(handle, target, count, cpu);
    }

    private static JsonObject planResponse(Request request, CraftPlanResult result) {
        CraftPlanResult r = result == null ? CraftPlanResult.failure(null, "crafting calculation produced no result")
            : result;
        JsonObject out = new JsonObject();
        out.add("resource", CraftJson.copy(request.target.resource));
        out.addProperty("count", request.count);
        out.addProperty("feasible", r.feasible);
        out.addProperty("bytes", r.bytes);
        if (r.error != null && !r.error.isEmpty()) out.addProperty("error", r.error);
        if (!r.plan.isEmpty()) {
            JsonArray planArray = new JsonArray();
            for (JsonObject entry : r.plan) {
                planArray.add(CraftJson.copy(entry));
            }
            out.add("plan", planArray);
        }
        return out;
    }

    private void submitOrder(Request request, CraftPlanResult result, CompletableFuture<Object> future) {
        CraftPlanResult r = result == null ? CraftPlanResult.failure(null, "crafting calculation produced no result")
            : result;
        if (!r.feasible) {
            String error = r.error == null || r.error.isEmpty() ? "crafting plan is not feasible" : r.error;
            future.completeExceptionally(new RpcException(ErrorCodes.CRAFT_FAILED, error));
            return;
        }
        final AtomicReference<JobRecord> bound = new AtomicReference<JobRecord>();
        CraftJobListener listener = new CraftJobListener() {

            @Override
            public void onStateChange() {
                JobRecord rec = bound.get();
                if (rec != null) syncJob(rec);
            }
        };
        CraftSubmission submission = access.submit(request.handle, r, request.cpu, listener);
        if (submission == null || submission.handle == null) {
            throw new TeaException(ErrorCodes.INTERNAL, "Crafting submission returned no job handle");
        }
        String jobId = submission.jobId == null ? "" : submission.jobId;
        if (jobId.isEmpty()) {
            throw new TeaException(ErrorCodes.INTERNAL, "Crafting job has no job id");
        }
        JobRecord rec = new JobRecord(
            jobId,
            request.handle,
            request.target,
            request.count,
            submission.cpu,
            submission.handle,
            gameTime.getAsLong());
        bound.set(rec);
        jobs.put(jobId, rec);
        publishState(rec);
        syncJob(rec);
        JsonObject out = new JsonObject();
        out.addProperty("jobId", jobId);
        if (submission.cpu != null) out.add("cpu", cpuRef(submission.cpu));
        out.add("resource", CraftJson.copy(rec.resource));
        out.addProperty("count", request.count);
        future.complete(out);
    }

    // ---------------------------------------------------------------------
    // Job registry / state transitions
    // ---------------------------------------------------------------------

    private void syncJob(JobRecord rec) {
        if (rec == null || rec.state != CraftJobState.RUNNING) return;
        try {
            if (rec.handle.isCancelled()) {
                transition(rec, CraftJobState.CANCELLED, null);
                return;
            }
            if (rec.handle.isDone()) {
                transition(rec, CraftJobState.DONE, null);
                return;
            }
            CraftProgress progress = rec.handle.progress();
            if (progress != null) rec.progress = progress;
        } catch (RuntimeException ignored) {
            // A misbehaving handle must not break status/list or the tick task.
        }
    }

    private boolean transition(JobRecord rec, CraftJobState newState, String error) {
        if (rec == null || newState == null || newState == CraftJobState.RUNNING) return false;
        if (rec.state != CraftJobState.RUNNING) return false;
        rec.state = newState;
        rec.error = error;
        publishState(rec);
        return true;
    }

    private void publishState(JobRecord rec) {
        JsonObject data = new JsonObject();
        data.addProperty("jobId", rec.jobId);
        data.addProperty("handle", rec.networkHandle);
        data.addProperty("state", rec.state.wire);
        data.add("resource", CraftJson.copy(rec.resource));
        data.addProperty("count", rec.count);
        if (rec.cpu != null) data.add("cpu", cpuRef(rec.cpu));
        if (rec.error != null && !rec.error.isEmpty()) data.addProperty("error", rec.error);
        events.publish(EVENT_CRAFT_STATE, data, rec.networkHandle);
    }

    private static JsonObject renderJobView(JobRecord rec) {
        JsonObject out = new JsonObject();
        out.addProperty("jobId", rec.jobId);
        out.addProperty("handle", rec.networkHandle);
        out.addProperty("state", rec.state.wire);
        out.add("resource", CraftJson.copy(rec.resource));
        out.addProperty("count", rec.count);
        if (rec.cpu != null) out.add("cpu", cpuRef(rec.cpu));
        out.addProperty("startedTick", rec.startedTick);
        if (rec.progress != null) {
            JsonObject progress = rec.progress.toJson();
            if (progress.entrySet()
                .size() > 0) out.add("progress", progress);
        }
        if (rec.error != null && !rec.error.isEmpty()) out.addProperty("error", rec.error);
        return out;
    }

    private static JsonObject cpuRef(CraftCpuInfo cpu) {
        JsonObject out = new JsonObject();
        out.addProperty("id", cpu.id == null ? "" : cpu.id);
        out.addProperty("name", cpu.name == null ? "" : cpu.name);
        return out;
    }

    private static final Comparator<CraftCpuInfo> CPU_ORDER = new Comparator<CraftCpuInfo>() {

        @Override
        public int compare(CraftCpuInfo a, CraftCpuInfo b) {
            int cmp = a.id.compareTo(b.id);
            if (cmp != 0) return cmp;
            return a.name.compareTo(b.name);
        }
    };

    private static final class Request {

        final String handle;
        final CraftTarget target;
        final long count;
        final String cpu;

        Request(String handle, CraftTarget target, long count, String cpu) {
            this.handle = handle;
            this.target = target;
            this.count = count;
            this.cpu = cpu;
        }
    }

    private static final class JobRecord {

        final String jobId;
        final String networkHandle;
        final JsonObject resource;
        final long count;
        final CraftCpuInfo cpu;
        final CraftJobHandle handle;
        final long startedTick;
        CraftJobState state = CraftJobState.RUNNING;
        CraftProgress progress;
        String error;

        JobRecord(String jobId, String networkHandle, CraftTarget target, long count, CraftCpuInfo cpu,
            CraftJobHandle handle, long startedTick) {
            this.jobId = jobId;
            this.networkHandle = networkHandle;
            this.resource = CraftJson.copy(target.resource);
            this.count = count;
            this.cpu = cpu;
            this.handle = handle;
            this.startedTick = startedTick;
        }
    }
}
