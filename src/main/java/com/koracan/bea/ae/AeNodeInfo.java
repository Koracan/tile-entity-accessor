package com.koracan.bea.ae;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;
import com.koracan.bea.model.Pos;

/** Read-only snapshot of one AE grid node. */
public final class AeNodeInfo {

    public final String type;
    public final String name;
    public final Pos pos;
    public final boolean active;
    public final boolean meetsChannelRequirements;
    public final List<String> flags;

    public AeNodeInfo(String type, String name, Pos pos, boolean active, boolean meetsChannelRequirements,
        List<String> flags) {
        this.type = type == null ? "" : type;
        this.name = name == null ? "" : name;
        this.pos = pos == null ? new Pos(0, 0, 0, 0) : pos;
        this.active = active;
        this.meetsChannelRequirements = meetsChannelRequirements;
        this.flags = flags == null ? Collections.<String>emptyList()
            : Collections.unmodifiableList(new ArrayList<String>(flags));
    }

    public JsonObject toJson() {
        JsonObject o = new JsonObject();
        o.addProperty("type", type);
        o.addProperty("name", name);
        o.add("pos", AeJson.pos(pos));
        o.addProperty("active", active);
        o.addProperty("meetsChannelRequirements", meetsChannelRequirements);
        JsonArray flagArray = new JsonArray();
        for (String flag : flags) {
            flagArray.add(new JsonPrimitive(flag));
        }
        o.add("flags", flagArray);
        return o;
    }
}
