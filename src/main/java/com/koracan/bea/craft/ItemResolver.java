package com.koracan.bea.craft;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;

import com.google.gson.JsonArray;
import com.koracan.bea.model.ErrorCodes;
import com.koracan.bea.model.ItemQuery;
import com.koracan.bea.model.ItemStackData;
import com.koracan.bea.rpc.RpcException;

/** Resolves a user supplied item query against a set of known item prototypes. */
public final class ItemResolver {

    private ItemResolver() {}

    public static ItemStackData resolve(String query, Collection<ItemStackData> knownItems) {
        if (query == null || query.isEmpty()) {
            throw new RpcException(ErrorCodes.NOT_FOUND, "Item query must not be empty");
        }
        LinkedHashMap<String, ItemStackData> distinct = new LinkedHashMap<String, ItemStackData>();
        if (knownItems != null) {
            for (ItemStackData stack : knownItems) {
                if (stack == null) continue;
                if (!ItemQuery.matches(stack, query)) continue;
                String key = stockKey(stack);
                if (!distinct.containsKey(key)) distinct.put(key, stack);
            }
        }
        if (distinct.isEmpty()) {
            throw new RpcException(ErrorCodes.NOT_FOUND, "No known recipe output matches item query: " + query);
        }
        if (distinct.size() > 1) {
            JsonArray data = new JsonArray();
            List<String> names = new ArrayList<String>();
            for (ItemStackData stack : distinct.values()) {
                data.add(
                    stack.withCount(1)
                        .toJson(false));
                names.add(stack.item + (stack.meta != 0 ? "@" + stack.meta : ""));
            }
            throw new RpcException(ErrorCodes.AMBIGUOUS, "Ambiguous item query '" + query + "' matches " + names, data);
        }
        return distinct.values()
            .iterator()
            .next()
            .withCount(1);
    }

    private static String stockKey(ItemStackData stack) {
        return stack.item + "\u0000" + stack.meta + "\u0000" + stack.nbtDigest;
    }
}
