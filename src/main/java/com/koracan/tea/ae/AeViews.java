package com.koracan.tea.ae;

import java.util.List;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;
import com.koracan.tea.model.ItemLookup;
import com.koracan.tea.model.Pos;

public final class AeViews {

    private AeViews() {}

    public static JsonObject pos(Pos pos) {
        JsonObject o = new JsonObject();
        o.addProperty("dim", pos.dim);
        o.addProperty("x", pos.x);
        o.addProperty("y", pos.y);
        o.addProperty("z", pos.z);
        return o;
    }

    public static JsonObject energy(AeEnergyInfo energy) {
        JsonObject o = new JsonObject();
        o.addProperty("stored", energy.stored);
        o.addProperty("maxStored", energy.maxStored);
        o.addProperty("avgUsage", energy.avgUsage);
        o.addProperty("avgInjection", energy.avgInjection);
        return o;
    }

    public static JsonObject networkSummary(AeNetworkSummary network) {
        JsonObject o = new JsonObject();
        o.addProperty("handle", network.handle);
        o.addProperty("powered", network.powered);
        o.addProperty("nodeCount", network.nodeCount);
        o.addProperty("itemTypes", network.itemTypes);
        o.addProperty("fluidTypes", network.fluidTypes);
        o.addProperty("craftingCpus", network.craftingCpus);
        o.addProperty("busyCpus", network.busyCpus);
        return o;
    }

    public static JsonObject networks(List<AeNetworkSummary> networks) {
        JsonObject o = new JsonObject();
        JsonArray array = new JsonArray();
        if (networks != null) {
            for (AeNetworkSummary network : networks) {
                if (network != null) array.add(networkSummary(network));
            }
        }
        o.add("networks", array);
        return o;
    }

    public static JsonObject networkGet(AeNetworkPage result) {
        AeNetworkView view = result.view;
        AeTopologyQuery.Page page = result.page;
        JsonObject out = new JsonObject();
        JsonObject network = new JsonObject();
        network.addProperty("handle", view.handle);
        network.addProperty("powered", view.powered);
        network.add("energy", energy(view.energy));
        JsonObject counts = new JsonObject();
        counts.addProperty("total", page.total);
        counts.addProperty("inScope", page.inScope);
        counts.addProperty("matched", page.matched);
        network.add("counts", counts);
        out.add("network", network);
        JsonArray nodes = new JsonArray();
        for (AeTopologyQuery.NodePage nodePage : page.nodes) {
            nodes.add(nodePage(nodePage));
        }
        out.add("nodes", nodes);
        out.addProperty("truncated", page.truncated);
        String nextCursor = page.nextCursor();
        if (nextCursor != null) out.addProperty("nextCursor", nextCursor);
        return out;
    }

    private static JsonObject nodePage(AeTopologyQuery.NodePage nodePage) {
        AeTopologyNode node = nodePage.node;
        JsonObject o = new JsonObject();
        o.addProperty("handle", node.handle);
        o.add("pos", pos(node.pos));
        String sideName = AeTopologyNode.sideName(node.side);
        if (sideName != null) o.addProperty("side", sideName);
        o.addProperty("type", node.type);
        o.addProperty("name", node.name);
        o.addProperty("active", node.active);
        o.addProperty("meetsChannel", node.meetsChannel);
        JsonArray flags = new JsonArray();
        for (String flag : node.flags) {
            if (flag != null) flags.add(new JsonPrimitive(flag));
        }
        o.add("flags", flags);
        JsonArray links = new JsonArray();
        for (AeTopologyQuery.LinkView view : nodePage.links) {
            AeTopologyLink link = view.link;
            JsonObject l = new JsonObject();
            l.addProperty("to", link.to);
            l.add("pos", pos(link.pos));
            String targetSide = AeTopologyNode.sideName(link.side);
            if (targetSide != null) l.addProperty("side", targetSide);
            l.addProperty("inScope", view.inScope);
            if (link.channels != null) l.addProperty("channels", link.channels.intValue());
            links.add(l);
        }
        o.add("links", links);
        return o;
    }

    public static JsonObject networkResolve(AeResolveResult result) {
        JsonObject out = new JsonObject();
        out.addProperty("handle", result.handle);
        JsonArray nodes = new JsonArray();
        for (AeResolvedNode node : result.nodes) {
            JsonObject o = new JsonObject();
            o.addProperty("handle", node.handle);
            o.add("pos", pos(node.pos));
            String sideName = AeTopologyNode.sideName(node.side);
            if (sideName != null) o.addProperty("side", sideName);
            o.addProperty("type", node.type);
            o.addProperty("name", node.name);
            nodes.add(o);
        }
        out.add("nodes", nodes);
        return out;
    }

    public static JsonObject storageList(StorageListResponse result, ItemLookup lookup) {
        JsonObject out = new JsonObject();
        JsonArray resources = new JsonArray();
        for (AeStoredResource entry : result.resources) {
            JsonObject json = AeResourceViews.storedToJson(entry, result.includeNbt, lookup);
            if (json != null) resources.add(json);
        }
        out.add("resources", resources);
        out.addProperty("matched", result.matched);
        JsonObject totalTypes = new JsonObject();
        totalTypes.addProperty("item", result.itemTypes);
        totalTypes.addProperty("fluid", result.fluidTypes);
        out.add("totalTypes", totalTypes);
        if (result.nextOffset != null) out.addProperty("nextCursor", String.valueOf(result.nextOffset));
        return out;
    }

    public static JsonObject storageGet(StorageGetResponse result) {
        JsonObject out = new JsonObject();
        out.addProperty("stored", result.stored);
        out.addProperty("craftable", result.craftable);
        return out;
    }
}
