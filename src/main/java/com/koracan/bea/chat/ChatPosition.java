package com.koracan.bea.chat;

import com.google.gson.JsonObject;

/** A player position in a dimension (floating point, as reported by Minecraft). */
public final class ChatPosition {

    public final int dim;
    public final double x;
    public final double y;
    public final double z;

    public ChatPosition(int dim, double x, double y, double z) {
        this.dim = dim;
        this.x = x;
        this.y = y;
        this.z = z;
    }

    public JsonObject toJson() {
        JsonObject json = new JsonObject();
        json.addProperty("dim", dim);
        json.addProperty("x", x);
        json.addProperty("y", y);
        json.addProperty("z", z);
        return json;
    }
}
