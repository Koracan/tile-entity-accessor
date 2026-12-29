package com.koracan.tea.ae;

import java.util.List;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;
import com.koracan.tea.core.JsonParams;
import com.koracan.tea.model.Pos;

/** Pure JSON-facing logic for {@code ae.list}, {@code ae.network.get} and {@code ae.network.resolve}. */
public final class AeNetworkService {

    private final AeNetworkReadAccess access;

    public AeNetworkService(AeNetworkReadAccess access) {
        if (access == null) throw new IllegalArgumentException("access must not be null");
        this.access = access;
    }

    public JsonObject listNetworks() {
        List<AeNetworkSummary> networks = access.listNetworks();
        return AeJson.listResponse(networks);
    }

    public JsonObject networkGet(JsonObject params) {
        JsonObject p = params == null ? new JsonObject() : params;
        String handle = JsonParams.requireNonEmptyString(p, "handle", "handle");
        JsonObject scopeJson = JsonParams.optionalObject(p, "scope", "scope");
        JsonObject filterJson = JsonParams.optionalObject(p, "filter", "filter");
        int limit = AeTopologyQuery.parseLimit(JsonParams.optionalInt(p, "limit", "limit"));
        String cursor = JsonParams.optionalString(p, "cursor", "cursor");
        int offset = cursor == null ? 0 : AeTopologyQuery.parseCursor(cursor);
        AeTopologyQuery.validate(scopeJson, filterJson);

        AeNetworkView view = access.readNetwork(handle);
        AeTopologyQuery.Page page = AeTopologyQuery.query(view.nodes, scopeJson, filterJson, offset, limit);
        JsonObject out = new JsonObject();
        out.add("network", networkSummaryJson(view, page));
        JsonArray nodes = new JsonArray();
        for (AeTopologyQuery.NodePage nodePage : page.nodes) {
            nodes.add(nodePageJson(nodePage));
        }
        out.add("nodes", nodes);
        out.addProperty("truncated", page.truncated);
        String nextCursor = page.nextCursor();
        if (nextCursor != null) out.addProperty("nextCursor", nextCursor);
        return out;
    }

    public JsonObject networkResolve(JsonObject params) {
        JsonObject p = params == null ? new JsonObject() : params;
        JsonObject posObj = JsonParams.requireObject(p, "pos", "pos");
        Pos pos = parsePos(posObj, "pos");
        Integer side = null;
        if (JsonParams.has(p, "side")) {
            side = parseSideParam(p.get("side"));
        }
        AeResolveResult result = access.resolve(pos.dim, pos.x, pos.y, pos.z, side);
        JsonObject out = new JsonObject();
        out.addProperty("handle", result.handle);
        JsonArray nodes = new JsonArray();
        for (AeResolvedNode node : result.nodes) {
            nodes.add(nodeRefJson(node));
        }
        out.add("nodes", nodes);
        return out;
    }

    private static JsonObject networkSummaryJson(AeNetworkView view, AeTopologyQuery.Page page) {
        JsonObject network = new JsonObject();
        network.addProperty("handle", view.handle);
        network.addProperty("powered", view.powered);
        network.add("energy", view.energy.toJson());
        JsonObject counts = new JsonObject();
        counts.addProperty("total", page.total);
        counts.addProperty("inScope", page.inScope);
        counts.addProperty("matched", page.matched);
        network.add("counts", counts);
        return network;
    }

    private static JsonObject nodePageJson(AeTopologyQuery.NodePage nodePage) {
        AeTopologyNode node = nodePage.node;
        JsonObject o = new JsonObject();
        o.addProperty("handle", node.handle);
        o.add("pos", AeJson.pos(node.pos));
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
            l.add("pos", AeJson.pos(link.pos));
            String targetSide = AeTopologyNode.sideName(link.side);
            if (targetSide != null) l.addProperty("side", targetSide);
            l.addProperty("inScope", view.inScope);
            if (link.channels != null) l.addProperty("channels", link.channels.intValue());
            links.add(l);
        }
        o.add("links", links);
        return o;
    }

    private static JsonObject nodeRefJson(AeResolvedNode node) {
        JsonObject o = new JsonObject();
        o.addProperty("handle", node.handle);
        o.add("pos", AeJson.pos(node.pos));
        String sideName = AeTopologyNode.sideName(node.side);
        if (sideName != null) o.addProperty("side", sideName);
        o.addProperty("type", node.type);
        o.addProperty("name", node.name);
        return o;
    }

    private static Integer parseSideParam(JsonElement el) {
        if (el == null || el.isJsonNull()) return null;
        if (el.isJsonPrimitive() && el.getAsJsonPrimitive()
            .isString()) {
            Integer side = AeTopologyNode.sideOrdinal(el.getAsString());
            if (side == null) {
                throw JsonParams.invalid("parameter 'side' must be one of down|up|north|south|east|west");
            }
            return side;
        }
        if (el.isJsonPrimitive() && el.getAsJsonPrimitive()
            .isNumber()) {
            int value = JsonParams.asInt(el, "side");
            if (value < -1 || value > 6) {
                throw JsonParams.invalid("parameter 'side' must be one of down|up|north|south|east|west");
            }
            return Integer.valueOf(value);
        }
        throw JsonParams.invalid("parameter 'side' must be one of down|up|north|south|east|west");
    }

    private static Pos parsePos(JsonObject pos, String path) {
        int dim = requireInt(pos, "dim", path + ".dim");
        int x = requireInt(pos, "x", path + ".x");
        int y = requireInt(pos, "y", path + ".y");
        int z = requireInt(pos, "z", path + ".z");
        return new Pos(dim, x, y, z);
    }

    private static int requireInt(JsonObject obj, String key, String path) {
        if (!JsonParams.has(obj, key)) throw JsonParams.invalid("missing required parameter '" + path + "'");
        return JsonParams.asInt(obj.get(key), path);
    }
}
