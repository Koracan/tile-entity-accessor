package com.koracan.bea.ae;

import java.util.List;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.koracan.bea.model.Pos;

/** JSON shape helpers for the AE RPC responses. */
public final class AeJson {

    private AeJson() {}

    public static JsonObject pos(Pos pos) {
        JsonObject o = new JsonObject();
        o.addProperty("dim", pos.dim);
        o.addProperty("x", pos.x);
        o.addProperty("y", pos.y);
        o.addProperty("z", pos.z);
        return o;
    }

    public static JsonObject listResponse(List<AeNetworkSummary> networks) {
        JsonObject o = new JsonObject();
        JsonArray array = new JsonArray();
        if (networks != null) {
            for (AeNetworkSummary network : networks) {
                if (network != null) array.add(network.toJson());
            }
        }
        o.add("networks", array);
        return o;
    }

    public static JsonObject inspectResponse(AeNetworkDetails details, boolean includeNbt) {
        return details.toJson(includeNbt);
    }
}
