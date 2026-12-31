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

import com.koracan.tea.TeaMod;
import com.koracan.tea.model.ErrorCodes;
import com.koracan.tea.model.EventSink;
import com.koracan.tea.model.ItemLookup;
import com.koracan.tea.model.TeaException;
import com.koracan.tea.rpc.RpcException;

public final class AeCraftService {

    public static final String EVENT_CRAFT_STATE = "ae.craft.state";

    private final AeCraftAccess access;
    private final EventSink events;
    private final LongSupplier gameTime;
    private final CraftTargetParser targetParser;
    private final ItemLookup lookup;
    private final Map<String, JobRecord> jobs = new LinkedHashMap<String, JobRecord>();

    public AeCraftService(AeCraftAccess access, EventSink events, LongSupplier gameTime,
        CraftTargetParser targetParser) {
        this(access, events, gameTime, targetParser, ItemLookup.empty());
    }

    public AeCraftService(AeCraftAccess access, EventSink events, LongSupplier gameTime, CraftTargetParser targetParser,
        ItemLookup lookup) {
        if (access == null) throw new IllegalArgumentException("access must not be null");
        if (events == null) throw new IllegalArgumentException("events must not be null");
        if (gameTime == null) throw new IllegalArgumentException("gameTime must not be null");
        if (targetParser == null) throw new IllegalArgumentException("targetParser must not be null");
        this.access = access;
        this.events = events;
        this.gameTime = gameTime;
        this.targetParser = targetParser;
        this.lookup = lookup == null ? ItemLookup.empty() : lookup;
    }

    public CompletionStage<CraftPlanResponse> plan(CraftPlanRequest request) {
        final Request parsed = toRequest(request.handle, request.resource, request.count, null);
        final CompletableFuture<CraftPlanResponse> future = new CompletableFuture<CraftPlanResponse>();
        access.beginSimulation(parsed.handle, parsed.target, new CraftSimulationCallback() {

            @Override
            public void onSimulationComplete(CraftPlanResult result) {
                try {
                    future.complete(planResponse(parsed, result));
                } catch (RuntimeException e) {
                    future.completeExceptionally(e);
                }
            }
        });
        return future;
    }

    public CompletionStage<CraftOrderResponse> order(CraftOrderRequest request) {
        final Request parsed = toRequest(request.handle, request.resource, request.count, request.cpu);
        final CompletableFuture<CraftOrderResponse> future = new CompletableFuture<CraftOrderResponse>();
        access.beginSimulation(parsed.handle, parsed.target, new CraftSimulationCallback() {

            @Override
            public void onSimulationComplete(CraftPlanResult result) {
                try {
                    submitOrder(parsed, result, future);
                } catch (RuntimeException e) {
                    future.completeExceptionally(e);
                }
            }
        });
        return future;
    }

    public CraftListResponse list(CraftListRequest request) {
        String handle = request.handle;
        List<CraftCpuInfo> cpus = access.cpus(handle);
        List<CraftCpuInfo> sorted = new ArrayList<CraftCpuInfo>();
        if (cpus != null) {
            for (CraftCpuInfo cpu : cpus) {
                if (cpu != null) sorted.add(cpu);
            }
        }
        Collections.sort(sorted, CPU_ORDER);
        List<CraftJobView> views = new ArrayList<CraftJobView>();
        for (JobRecord rec : new ArrayList<JobRecord>(jobs.values())) {
            if (!rec.networkHandle.equals(handle)) continue;
            syncJob(rec);
            views.add(viewOf(rec));
        }
        return new CraftListResponse(sorted, views);
    }

    public CraftJobView status(CraftJobRequest request) {
        String jobId = request.jobId;
        JobRecord rec = jobs.get(jobId);
        if (rec == null) throw new RpcException(ErrorCodes.NOT_FOUND, "Unknown craft job: " + jobId);
        syncJob(rec);
        return viewOf(rec);
    }

    public CraftCancelResponse cancel(CraftJobRequest request) {
        String jobId = request.jobId;
        JobRecord rec = jobs.get(jobId);
        if (rec == null) throw new RpcException(ErrorCodes.NOT_FOUND, "Unknown craft job: " + jobId);
        boolean cancelled = false;
        if (rec.state == CraftJobState.RUNNING) {
            try {
                rec.handle.cancel();
            } catch (RuntimeException e) {
                TeaMod.LOG.debug("ae craft: failed to cancel crafting handle for job " + rec.jobId, e);
            }
            syncJob(rec);
            if (rec.state == CraftJobState.RUNNING) {
                transition(rec, CraftJobState.CANCELLED, null);
            }
            cancelled = rec.state == CraftJobState.CANCELLED;
        }
        return new CraftCancelResponse(cancelled);
    }

    public void onTick() {
        if (jobs.isEmpty()) return;
        for (JobRecord rec : new ArrayList<JobRecord>(jobs.values())) {
            if (rec.state == CraftJobState.RUNNING) syncJob(rec);
        }
    }

    boolean markFailed(String jobId, String error) {
        JobRecord rec = jobs.get(jobId);
        if (rec == null) return false;
        String message = error == null || error.isEmpty() ? "crafting job failed" : error;
        return transition(rec, CraftJobState.FAILED, message);
    }

    private Request toRequest(String handle, com.koracan.tea.ae.ResourceStack resource, long count, String cpu) {
        CraftTarget target = targetParser.parse(resource, count);
        if (target == null) throw ErrorCodes.invalidParams("parameter 'resource' could not be parsed");
        return new Request(handle, target, count, cpu);
    }

    private static CraftPlanResponse planResponse(Request request, CraftPlanResult result) {
        CraftPlanResult r = result == null ? CraftPlanResult.failure(null, "crafting calculation produced no result")
            : result;
        return new CraftPlanResponse(request.target.resource, request.count, r.feasible, r.bytes, r.error, r.plan);
    }

    private void submitOrder(Request request, CraftPlanResult result, CompletableFuture<CraftOrderResponse> future) {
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
            request.target.resource,
            request.count,
            submission.cpu,
            submission.handle,
            gameTime.getAsLong());
        bound.set(rec);
        jobs.put(jobId, rec);
        publishState(rec);
        syncJob(rec);
        future.complete(new CraftOrderResponse(jobId, submission.cpu, rec.resource, request.count));
    }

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
        } catch (RuntimeException e) {
            TeaMod.LOG.debug("ae craft: failed to read crafting job state for job " + rec.jobId, e);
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
        CraftJobView view = viewOf(rec);
        events.publish(EVENT_CRAFT_STATE, AeCraftViews.stateEvent(view, lookup), rec.networkHandle);
    }

    private static CraftJobView viewOf(JobRecord rec) {
        return new CraftJobView(
            rec.jobId,
            rec.networkHandle,
            rec.state,
            rec.resource,
            rec.count,
            rec.cpu,
            rec.startedTick,
            rec.progress,
            rec.error);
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
        final com.koracan.tea.ae.ResourceStack resource;
        final long count;
        final CraftCpuInfo cpu;
        final CraftJobHandle handle;
        final long startedTick;
        CraftJobState state = CraftJobState.RUNNING;
        CraftProgress progress;
        String error;

        JobRecord(String jobId, String networkHandle, com.koracan.tea.ae.ResourceStack resource, long count,
            CraftCpuInfo cpu, CraftJobHandle handle, long startedTick) {
            this.jobId = jobId;
            this.networkHandle = networkHandle;
            this.resource = resource;
            this.count = count;
            this.cpu = cpu;
            this.handle = handle;
            this.startedTick = startedTick;
        }
    }
}
