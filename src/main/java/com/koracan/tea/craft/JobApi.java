package com.koracan.tea.craft;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.koracan.tea.model.ItemLookup;
import com.koracan.tea.model.TeaException;
import com.koracan.tea.rpc.ApiModule;
import com.koracan.tea.rpc.ApiRegistry;
import com.koracan.tea.rpc.Params;
import com.koracan.tea.rpc.RpcContext;
import com.koracan.tea.rpc.RpcException;
import com.koracan.tea.rpc.RpcMethod;

public final class JobApi implements ApiModule {

    private final CraftJobEngine engine;
    private final ItemLookup lookup;

    public JobApi(CraftJobEngine engine, ItemLookup lookup) {
        if (engine == null) throw new IllegalArgumentException("engine must not be null");
        this.engine = engine;
        this.lookup = lookup == null ? ItemLookup.empty() : lookup;
    }

    @Override
    public void register(ApiRegistry registry) {
        registry.register("job.status", new RpcMethod<CraftRequests.JobId, CraftResults.JobStatus>() {

            @Override
            public CraftRequests.JobId parse(Params params) {
                return new CraftRequests.JobId(CraftParams.requiredNonBlank(params, "jobId"));
            }

            @Override
            public CraftResults.JobStatus invoke(CraftRequests.JobId request, RpcContext ctx) {
                try {
                    return engine.status(request.jobId);
                } catch (TeaException e) {
                    throw new RpcException(e.code, e.getMessage());
                }
            }

            @Override
            public JsonElement encode(CraftResults.JobStatus result) {
                return CraftViews.jobStatus(result, lookup);
            }
        });
        registry.register("job.list", new RpcMethod<CraftRequests.Empty, CraftResults.JobList>() {

            @Override
            public CraftRequests.Empty parse(Params params) {
                return CraftRequests.Empty.INSTANCE;
            }

            @Override
            public CraftResults.JobList invoke(CraftRequests.Empty request, RpcContext ctx) {
                try {
                    return engine.list();
                } catch (TeaException e) {
                    throw new RpcException(e.code, e.getMessage());
                }
            }

            @Override
            public JsonElement encode(CraftResults.JobList result) {
                return CraftViews.jobList(result, lookup);
            }
        });
        registry.register("job.cancel", new RpcMethod<CraftRequests.JobId, CraftResults.JobCancel>() {

            @Override
            public CraftRequests.JobId parse(Params params) {
                return new CraftRequests.JobId(CraftParams.requiredNonBlank(params, "jobId"));
            }

            @Override
            public CraftResults.JobCancel invoke(CraftRequests.JobId request, RpcContext ctx) {
                try {
                    return engine.cancel(request.jobId);
                } catch (TeaException e) {
                    throw new RpcException(e.code, e.getMessage());
                }
            }

            @Override
            public JsonElement encode(CraftResults.JobCancel result) {
                JsonObject out = new JsonObject();
                out.addProperty("cancelled", result.cancelled);
                return out;
            }
        });
    }
}
