package com.koracan.tea.core;

import java.util.List;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.koracan.tea.model.ErrorCodes;
import com.koracan.tea.model.ItemNameIndex;
import com.koracan.tea.rpc.ApiModule;
import com.koracan.tea.rpc.ApiRegistry;
import com.koracan.tea.rpc.RpcContext;
import com.koracan.tea.rpc.RpcException;
import com.koracan.tea.rpc.RpcMethod;

/** JSON-RPC module exposing {@code items.resolve}, backed by the NEI item panel CSV index. */
public final class ItemApi implements ApiModule {

    public static final int DEFAULT_LIMIT = 50;
    public static final int MAX_LIMIT = 200;

    @Override
    public void register(ApiRegistry registry) {
        registry.register("items.resolve", new RpcMethod() {

            @Override
            public Object invoke(JsonObject params, RpcContext ctx) {
                return resolve(params);
            }
        });
    }

    public JsonObject resolve(JsonObject params) {
        JsonObject p = params == null ? new JsonObject() : params;
        String query = JsonParams.requireNonEmptyString(p, "query", "query");
        ItemNameIndex index = ItemNameIndex.current();
        if (!index.isLoaded()) {
            throw new RpcException(
                ErrorCodes.UNSUPPORTED,
                "Item name index is not loaded; place the NEI itempanel.csv in the server config directory (see server-setup docs)");
        }
        Integer limitParam = JsonParams.optionalInt(p, "limit", "limit");
        int limit = limitParam == null ? DEFAULT_LIMIT : limitParam.intValue();
        if (limit <= 0) throw JsonParams.invalid("parameter 'limit' must be a positive integer");
        if (limit > MAX_LIMIT) limit = MAX_LIMIT;
        String cursor = JsonParams.optionalString(p, "cursor", "cursor");
        int offset = cursor == null ? 0 : parseCursor(cursor);

        List<ItemNameIndex.Match> matches = index.search(query);
        int total = matches.size();
        int start = Math.min(offset, total);
        int end = (int) Math.min((long) total, (long) start + limit);
        JsonArray candidates = new JsonArray();
        for (int i = start; i < end; i++) {
            ItemNameIndex.Match match = matches.get(i);
            JsonObject item = match.entry.toJson();
            item.addProperty("match", match.kind);
            candidates.add(item);
        }
        JsonObject out = new JsonObject();
        out.addProperty("query", query);
        out.add("candidates", candidates);
        out.addProperty("total", total);
        if (end < total) out.addProperty("nextCursor", String.valueOf(end));
        return out;
    }

    private static int parseCursor(String cursor) {
        if (cursor.isEmpty()) throw JsonParams.invalid("parameter 'cursor' must be a non-negative integer");
        for (int i = 0; i < cursor.length(); i++) {
            char ch = cursor.charAt(i);
            if (ch < '0' || ch > '9') {
                throw JsonParams.invalid("parameter 'cursor' must be a non-negative integer");
            }
        }
        try {
            long value = Long.parseLong(cursor);
            if (value > Integer.MAX_VALUE) {
                throw JsonParams.invalid("parameter 'cursor' must be a non-negative integer");
            }
            return (int) value;
        } catch (NumberFormatException ex) {
            throw JsonParams.invalid("parameter 'cursor' must be a non-negative integer");
        }
    }
}
