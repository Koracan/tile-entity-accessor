package com.koracan.tea.core;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;
import com.koracan.tea.model.ErrorCodes;
import com.koracan.tea.model.ItemAliases;
import com.koracan.tea.model.ItemNameIndex;
import com.koracan.tea.model.ItemRegistryLookup;
import com.koracan.tea.model.ItemStackData;
import com.koracan.tea.model.OreDictionaryLookup;
import com.koracan.tea.rpc.ApiModule;
import com.koracan.tea.rpc.ApiRegistry;
import com.koracan.tea.rpc.RpcContext;
import com.koracan.tea.rpc.RpcException;
import com.koracan.tea.rpc.RpcMethod;

/**
 * JSON-RPC module exposing {@code items.resolve}, backed by the NEI item panel CSV index, a live item registry
 * fallback for exact registry names / {@code item@meta} missing from the CSV, and the live ore dictionary.
 */
public final class ItemApi implements ApiModule {

    public static final int DEFAULT_LIMIT = 50;
    public static final int MAX_LIMIT = 200;
    public static final String MATCH_ORE = "ore";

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

        List<JsonObject> all = new ArrayList<JsonObject>();
        Set<String> identities = new LinkedHashSet<String>();
        if (registryFallback != null) {
            all.add(registryFallback);
            identities.add(identityKey(registryFallback));
        }
        for (ItemNameIndex.Match match : matches) {
            JsonObject item = match.entry.toJson();
            item.addProperty("match", match.kind);
            addOres(item, match.entry.item, match.entry.meta);
            all.add(item);
            identities.add(identityKey(item));
        }

        String canonicalOre = OreDictionaryLookup.current()
            .canonicalOreName(expandedQuery);
        if (canonicalOre != null) {
            List<ItemStackData> members = new ArrayList<ItemStackData>(
                OreDictionaryLookup.current()
                    .ores(canonicalOre));
            Collections.sort(members, new Comparator<ItemStackData>() {

                @Override
                public int compare(ItemStackData a, ItemStackData b) {
                    if (a == null) return b == null ? 0 : 1;
                    if (b == null) return -1;
                    String ia = a.item == null ? "" : a.item;
                    String ib = b.item == null ? "" : b.item;
                    int c = ia.compareTo(ib);
                    if (c != 0) return c;
                    return Integer.compare(a.meta, b.meta);
                }
            });
            for (ItemStackData member : members) {
                if (member == null || member.item == null || member.item.isEmpty()) continue;
                JsonObject candidate = oreCandidate(member);
                if (!identities.add(identityKey(candidate))) continue;
                all.add(candidate);
            }
        }

        int total = all.size();
        int start = Math.min(offset, total);
        int end = (int) Math.min((long) total, (long) start + limit);
        JsonArray candidates = new JsonArray();
        for (int i = start; i < end; i++) candidates.add(all.get(i));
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
        addOres(candidate, canonical, meta);
        return candidate;
    }

    private JsonObject oreCandidate(ItemStackData member) {
        JsonObject candidate = new JsonObject();
        candidate.addProperty("item", ItemAliases.abbreviate(member.item));
        if (member.meta != 0) candidate.addProperty("meta", member.meta);
        if (member.meta >= 0) {
            String displayZh = ItemNameIndex.current()
                .displayZhFor(member.item, member.meta, false);
            if (!displayZh.isEmpty()) {
                candidate.addProperty("displayZh", displayZh);
            } else {
                String display = member.display;
                if (display == null || display.isEmpty()) {
                    display = registryLookup.displayName(member.item, member.meta);
                }
                if (display != null && !display.isEmpty()) candidate.addProperty("display", display);
            }
        } else if (member.display != null && !member.display.isEmpty()) {
            candidate.addProperty("display", member.display);
        }
        candidate.addProperty("match", MATCH_ORE);
        addOres(candidate, member.item, member.meta);
        return candidate;
    }

    private static void addOres(JsonObject candidate, String item, int meta) {
        JsonArray ores = new JsonArray();
        List<String> names = OreDictionaryLookup.current()
            .oreNames(item, meta);
        if (names != null) {
            for (String name : names) {
                if (name != null && !name.isEmpty()) ores.add(new JsonPrimitive(name));
            }
        }
        candidate.add("ores", ores);
    }

    private static String identityKey(JsonObject candidate) {
        JsonElement item = candidate.get("item");
        JsonElement meta = candidate.get("meta");
        String id = item == null ? "" : item.getAsString();
        int value = meta == null ? 0 : meta.getAsInt();
        return id + "|" + value;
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
