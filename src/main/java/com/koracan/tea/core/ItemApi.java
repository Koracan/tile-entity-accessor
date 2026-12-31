package com.koracan.tea.core;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.koracan.tea.model.ItemLookup;
import com.koracan.tea.model.ItemQueryText;
import com.koracan.tea.rpc.ApiModule;
import com.koracan.tea.rpc.ApiRegistry;
import com.koracan.tea.rpc.Params;
import com.koracan.tea.rpc.RpcContext;
import com.koracan.tea.rpc.RpcMethod;

public final class ItemApi implements ApiModule {

    public static final int DEFAULT_LIMIT = ItemResolveService.DEFAULT_LIMIT;
    public static final int MAX_LIMIT = ItemResolveService.MAX_LIMIT;
    public static final String MATCH_ORE = ItemResolveService.MATCH_ORE;

    private final ItemResolveService resolver;

    public ItemApi(ItemLookup lookup) {
        this.resolver = new ItemResolveService(lookup);
    }

    @Override
    public void register(ApiRegistry registry) {
        registry.register("items.resolve", new RpcMethod<ResolveRequest, ResolveResult>() {

            @Override
            public ResolveRequest parse(Params params) {
                return parseResolve(params);
            }

            @Override
            public ResolveResult invoke(ResolveRequest request, RpcContext ctx) {
                return resolver.resolve(request);
            }

            @Override
            public JsonElement encode(ResolveResult result) {
                return CoreViews.resolveJson(result);
            }
        });
    }

    public JsonObject resolve(JsonObject params) {
        return CoreViews.resolveJson(resolver.resolve(parseResolve(Params.of(params))));
    }

    private static ResolveRequest parseResolve(Params p) {
        ItemQueryText query = ItemQueryText.of(p.requireNonEmptyString("query"));
        int limit = Paging.parseLimit(p, DEFAULT_LIMIT, MAX_LIMIT);
        int offset = Paging.parseOffset(p);
        return new ResolveRequest(query, limit, offset);
    }
}
