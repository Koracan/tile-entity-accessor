package com.koracan.tea.craft;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;

import com.google.gson.JsonArray;
import com.koracan.tea.model.ErrorCodes;
import com.koracan.tea.model.ItemAliases;
import com.koracan.tea.model.ItemNameIndex;
import com.koracan.tea.model.ItemQuery;
import com.koracan.tea.model.ItemStackData;
import com.koracan.tea.rpc.RpcException;

/** Resolves a user supplied item query against a set of known item prototypes. */
public final class ItemResolver {

    private ItemResolver() {}

    public static ItemStackData resolve(String query, Collection<ItemStackData> knownItems) {
        if (query == null || query.isEmpty()) {
            throw new RpcException(ErrorCodes.NOT_FOUND, "Item query must not be empty");
        }
        LinkedHashMap<String, ItemStackData> distinct = new LinkedHashMap<String, ItemStackData>();
        int bestTier = 0;
        if (knownItems != null) {
            for (ItemStackData stack : knownItems) {
                if (stack == null) continue;
                if (!ItemQuery.matches(stack, query)) continue;
                int tier = matchTier(stack, query);
                if (tier > bestTier) {
                    bestTier = tier;
                    distinct.clear();
                } else if (tier < bestTier) {
                    continue;
                }
                String key = stockKey(stack);
                if (!distinct.containsKey(key)) distinct.put(key, stack);
            }
        }
        if (distinct.isEmpty()) {
            throw new RpcException(
                ErrorCodes.NOT_FOUND,
                "No known recipe output matches item query: " + ItemAliases.abbreviateQuery(query));
        }
        if (distinct.size() > 1) {
            JsonArray data = new JsonArray();
            List<String> names = new ArrayList<String>();
            for (ItemStackData stack : distinct.values()) {
                data.add(
                    stack.withCount(1)
                        .toJson(false));
                names.add(ItemAliases.format(stack.item, stack.meta));
            }
            throw new RpcException(
                ErrorCodes.AMBIGUOUS,
                "Ambiguous item query '" + ItemAliases.abbreviateQuery(query) + "' matches " + names,
                data);
        }
        return distinct.values()
            .iterator()
            .next()
            .withCount(1);
    }

    private static String stockKey(ItemStackData stack) {
        return stack.item + "\u0000" + stack.meta + "\u0000" + stack.nbtDigest;
    }

    /** Exact registry name (or registry@meta) beats exact display name, which beats substring display matches. */
    private static int matchTier(ItemStackData stack, String query) {
        String q = ItemAliases.expandQuery(query)
            .toLowerCase();
        if (stack.item.toLowerCase()
            .equals(q)
            || (stack.item + "@" + stack.meta).toLowerCase()
                .equals(q)) {
            return 3;
        }
        if (!stack.display.isEmpty() && stack.display.toLowerCase()
            .equals(q)) {
            return 2;
        }
        if (ItemNameIndex.current()
            .matchesExactDisplay(stack.item, stack.meta, query)) {
            return 2;
        }
        return 1;
    }
}
