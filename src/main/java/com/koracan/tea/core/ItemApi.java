package com.koracan.tea.core;

import java.util.List;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.koracan.tea.model.ErrorCodes;
import com.koracan.tea.model.ItemAliases;
import com.koracan.tea.model.ItemNameIndex;
import com.koracan.tea.model.ItemRegistryLookup;
import com.koracan.tea.rpc.ApiModule;
import com.koracan.tea.rpc.ApiRegistry;
import com.koracan.tea.rpc.RpcContext;
import com.koracan.tea.rpc.RpcException;
import com.koracan.tea.rpc.RpcMethod;

/**
 * JSON-RPC module exposing {@code items.resolve}, backed by the NEI item panel CSV index and a live item registry
 * fallback for exact registry names / {@code item@meta} missing from the CSV.
 */
public final class ItemApi implements ApiModule {

    public static final int DEFAULT_LIMIT = 50;
    public static final int MAX_LIMIT = 200;

    private final ItemRegistryLookup registryLookup;

    public ItemApi() {
        this(null);
    }

    public ItemApi(ItemRegistryLookup registryLookup) {
        this.registryLookup = registryLookup == null ? ItemRegistryLookup.NONE : registryLookup;
    }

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

        String expandedQuery = ItemAliases.expandQuery(query);
        List<ItemNameIndex.Match> matches = index.search(expandedQuery);
        JsonObject registryFallback = null;
        if (!hasExactItemMatch(matches)) registryFallback = registryCandidate(expandedQuery);
        int extra = registryFallback == null ? 0 : 1;
        int total = matches.size() + extra;
        int start = Math.min(offset, total);
        int end = (int) Math.min((long) total, (long) start + limit);
        JsonArray candidates = new JsonArray();
        for (int i = start; i < end; i++) {
            if (registryFallback != null && i == 0) {
                candidates.add(registryFallback);
            } else {
                ItemNameIndex.Match match = matches.get(i - extra);
                JsonObject item = match.entry.toJson();
                item.addProperty("match", match.kind);
                candidates.add(item);
            }
        }
        JsonObject out = new JsonObject();
        out.addProperty("query", ItemAliases.abbreviateQuery(query));
        out.add("candidates", candidates);
        out.addProperty("total", total);
        if (end < total) out.addProperty("nextCursor", String.valueOf(end));
        return out;
    }

    private static boolean hasExactItemMatch(List<ItemNameIndex.Match> matches) {
        for (ItemNameIndex.Match match : matches) {
            if (ItemNameIndex.MATCH_ITEM.equals(match.kind)) return true;
        }
        return false;
    }

    private JsonObject registryCandidate(String query) {
        String itemQuery = query;
        int meta = 0;
        int at = query.lastIndexOf('@');
        if (at >= 0) {
            itemQuery = query.substring(0, at);
            String metaText = query.substring(at + 1);
            if (itemQuery.isEmpty() || metaText.isEmpty()) return null;
            for (int i = 0; i < metaText.length(); i++) {
                char ch = metaText.charAt(i);
                if (ch < '0' || ch > '9') return null;
            }
            try {
                meta = Integer.parseInt(metaText);
            } catch (NumberFormatException ex) {
                return null;
            }
        }
        String canonical = registryLookup.canonicalName(itemQuery);
        if (canonical == null) return null;
        JsonObject candidate = new JsonObject();
        candidate.addProperty("item", ItemAliases.abbreviate(canonical));
        if (meta != 0) candidate.addProperty("meta", meta);
        String display = registryLookup.displayName(canonical, meta);
        if (display != null && !display.isEmpty()) candidate.addProperty("display", display);
        candidate.addProperty("match", ItemNameIndex.MATCH_ITEM);
        return candidate;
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
