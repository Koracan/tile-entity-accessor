package com.koracan.tea.ae.craft;

import java.util.concurrent.CompletionStage;
import java.util.function.LongSupplier;

import com.google.gson.JsonElement;
import com.koracan.tea.ae.AeNetworkIndex;
import com.koracan.tea.ae.ResourceParser;
import com.koracan.tea.ae.ResourceStack;
import com.koracan.tea.model.ErrorCodes;
import com.koracan.tea.model.EventSink;
import com.koracan.tea.model.ItemLookup;
import com.koracan.tea.rpc.ApiModule;
import com.koracan.tea.rpc.ApiRegistry;
import com.koracan.tea.rpc.AsyncRpcMethod;
import com.koracan.tea.rpc.Params;
import com.koracan.tea.rpc.RpcContext;
import com.koracan.tea.rpc.RpcMethod;

public final class AeCraftApi implements ApiModule {

    private final AeCraftService service;
    private final ItemLookup lookup;
    private final ResourceParser resources;

    public AeCraftApi(EventSink events, LongSupplier gameTime, ItemLookup lookup) {
        this(new AeNetworkIndex(), events, gameTime, lookup);
    }

    public AeCraftApi(AeNetworkIndex index, EventSink events, LongSupplier gameTime, ItemLookup lookup) {
        this(
            new AeCraftService(
                new Ae2CraftAccess(index, lookup),
                events,
                gameTime,
                AeCraftTargets.parser(lookup),
                lookup),
            lookup);
    }

    public AeCraftApi(AeCraftService service) {
        this(service, ItemLookup.empty());
    }

    public AeCraftApi(AeCraftService service, ItemLookup lookup) {
        if (service == null) throw new IllegalArgumentException("service must not be null");
        this.service = service;
        this.lookup = lookup == null ? ItemLookup.empty() : lookup;
        this.resources = new ResourceParser(this.lookup);
    }

    @Override
    public void register(ApiRegistry registry) {
        registry.register("ae.craft.plan", new AsyncRpcMethod<CraftPlanRequest, CraftPlanResponse>() {

            @Override
            public CraftPlanRequest parse(Params params) {
                String handle = params.requireNonEmptyString("handle");
                long count = params.requireLong("count");
                if (count <= 0) {
                    throw ErrorCodes.invalidParams("parameter 'count' must be a positive integer");
                }
                ResourceStack resource = parseResource(params, count);
                return new CraftPlanRequest(handle, resource, count);
            }

            @Override
            public CompletionStage<CraftPlanResponse> invoke(CraftPlanRequest request, RpcContext ctx) {
                return service.plan(request);
            }

            @Override
            public JsonElement encode(CraftPlanResponse result) {
                return AeCraftViews.plan(result, lookup);
            }
        });
        registry.register("ae.craft.order", new AsyncRpcMethod<CraftOrderRequest, CraftOrderResponse>() {

            @Override
            public CraftOrderRequest parse(Params params) {
                String handle = params.requireNonEmptyString("handle");
                long count = params.requireLong("count");
                if (count <= 0) {
                    throw ErrorCodes.invalidParams("parameter 'count' must be a positive integer");
                }
                String cpu = params.optionalNonEmptyString("cpu");
                ResourceStack resource = parseResource(params, count);
                return new CraftOrderRequest(handle, resource, count, cpu);
            }

            @Override
            public CompletionStage<CraftOrderResponse> invoke(CraftOrderRequest request, RpcContext ctx) {
                return service.order(request);
            }

            @Override
            public JsonElement encode(CraftOrderResponse result) {
                return AeCraftViews.order(result, lookup);
            }
        });
        registry.register("ae.craft.list", new RpcMethod<CraftListRequest, CraftListResponse>() {

            @Override
            public CraftListRequest parse(Params params) {
                return new CraftListRequest(params.requireNonEmptyString("handle"));
            }

            @Override
            public CraftListResponse invoke(CraftListRequest request, RpcContext ctx) {
                return service.list(request);
            }

            @Override
            public JsonElement encode(CraftListResponse result) {
                return AeCraftViews.list(result, lookup);
            }
        });
        registry.register("ae.craft.status", new RpcMethod<CraftJobRequest, CraftJobView>() {

            @Override
            public CraftJobRequest parse(Params params) {
                return new CraftJobRequest(params.requireNonEmptyString("jobId"));
            }

            @Override
            public CraftJobView invoke(CraftJobRequest request, RpcContext ctx) {
                return service.status(request);
            }

            @Override
            public JsonElement encode(CraftJobView result) {
                return AeCraftViews.job(result, lookup);
            }
        });
        registry.register("ae.craft.cancel", new RpcMethod<CraftJobRequest, CraftCancelResponse>() {

            @Override
            public CraftJobRequest parse(Params params) {
                return new CraftJobRequest(params.requireNonEmptyString("jobId"));
            }

            @Override
            public CraftCancelResponse invoke(CraftJobRequest request, RpcContext ctx) {
                return service.cancel(request);
            }

            @Override
            public JsonElement encode(CraftCancelResponse result) {
                return AeCraftViews.cancel(result);
            }
        });
    }

    private ResourceStack parseResource(Params params, long count) {
        Params resourceParams = params.requireObject("resource");
        return resources.parseSpec(resourceParams, "resource", count, false);
    }

    public void onTick() {
        service.onTick();
    }
}
