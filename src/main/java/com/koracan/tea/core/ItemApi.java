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
import com.koracan.tea.model.ItemLookup;
import com.koracan.tea.model.ItemNameIndex;
import com.koracan.tea.model.ItemStackData;
import com.koracan.tea.rpc.ApiModule;
import com.koracan.tea.rpc.ApiRegistry;
import com.koracan.tea.rpc.RawRpcMethod;
import com.koracan.tea.rpc.RpcContext;
import com.koracan.tea.rpc.RpcException;

public final class ItemApi implements ApiModule {

    public static final int DEFAULT_LIMIT = 50;
    public static final int MAX_LIMIT = 200;
    public static final String MATCH_ORE = "ore";

    private final ItemLookup lookup;

    public ItemApi(ItemLookup lookup) {
        this.lookup = lookup == null ? ItemLookup.empty() : lookup;
    }

    @Override
    public void register(ApiRegistry registry) {
        registry.register("items.resolve", new RawRpcMethod() {

            @Override
            public Object invoke(JsonObject params, RpcContext ctx) {
                return resolve(params);
            }
        });
    }

    public JsonObject resolve(JsonObject params) {
        JsonObject p = params == null ? new JsonObject() : params;
        String query = JsonParams.requireNonEmptyString(p, "query", "query");
        if (!lookup.indexLoaded()) {
            throw new RpcException(
                ErrorCodes.UNSUPPORTED,
                "Item name index is not loaded; place the NEI itempanel.csv in the server config directory");
        }
        Integer limitParam = JsonParams.optionalInt(p, "limit", "limit");
        int limit = limitParam == null ? DEFAULT_LIMIT : limitParam.intValue();
        if (limit <= 0) throw JsonParams.invalid("parameter 'limit' must be a positive integer");
        if (limit > MAX_LIMIT) limit = MAX_LIMIT;
        String cursor = JsonParams.optionalString(p, "cursor", "cursor");
        int offset = cursor == null ? 0 : parseCursor(cursor);

        List<ItemNameIndex.Match> matches = lookup.search(query);
        JsonObject registryFallback = null;
        if (!hasExactItemMatch(matches)) registryFallback = registryCandidate(query);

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

        String canonicalOre = lookup.canonicalOreName(query);
        if (canonicalOre != null) {
            List<ItemStackData> members = new ArrayList<ItemStackData>(lookup.ores(canonicalOre));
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
        out.addProperty("query", query);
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
        String canonical = lookup.canonicalItemName(itemQuery);
        if (canonical == null) return null;
        JsonObject candidate = new JsonObject();
        candidate.addProperty("item", canonical);
        if (meta != 0) candidate.addProperty("meta", meta);
        String display = lookup.displayName(canonical, meta);
        if (display != null && !display.isEmpty()) candidate.addProperty("display", display);
        candidate.addProperty("match", ItemNameIndex.MATCH_ITEM);
        addOres(candidate, canonical, meta);
        return candidate;
    }

    private JsonObject oreCandidate(ItemStackData member) {
        JsonObject candidate = new JsonObject();
        candidate.addProperty("item", member.item);
        if (member.meta != 0) candidate.addProperty("meta", member.meta);
        if (member.meta >= 0) {
            String displayZh = lookup.displayZh(member.item, member.meta, false);
            if (!displayZh.isEmpty()) {
                candidate.addProperty("displayZh", displayZh);
            } else {
                String display = member.display;
                if (display == null || display.isEmpty()) {
                    display = lookup.displayName(member.item, member.meta);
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

    private void addOres(JsonObject candidate, String item, int meta) {
        JsonArray ores = new JsonArray();
        List<String> names = lookup.oreNames(item, meta);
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
