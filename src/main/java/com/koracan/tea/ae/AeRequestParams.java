package com.koracan.tea.ae;

import com.google.gson.JsonObject;
import com.koracan.tea.model.ErrorCodes;
import com.koracan.tea.model.Pos;
import com.koracan.tea.rpc.Params;

public final class AeRequestParams {

    private AeRequestParams() {}

    public static Params nested(JsonObject object, String path) {
        if (object == null) {
            throw ErrorCodes.invalidParams("parameter '" + path + "' must be an object");
        }
        JsonObject wrapper = new JsonObject();
        wrapper.add(path, object);
        return Params.of(wrapper)
            .requireObject(path);
    }

    public static Pos parsePos(Params pos) {
        return new Pos(pos.requireInt("dim"), pos.requireInt("x"), pos.requireInt("y"), pos.requireInt("z"));
    }

    public static DimBox parseBox(Params box, String path) {
        if (box == null) return null;
        int dim = box.requireInt("dim");
        int[] min = box.requireIntArray("min", 3);
        int[] max = box.requireIntArray("max", 3);
        for (int i = 0; i < 3; i++) {
            if (min[i] > max[i]) {
                throw ErrorCodes
                    .invalidParams("parameter '" + path + ".min' must be <= '" + path + ".max' on every axis");
            }
        }
        return new DimBox(dim, min, max);
    }

    public static int parseLimit(Integer limitParam, int defaultLimit, int maxLimit, String path) {
        int limit = limitParam == null ? defaultLimit : limitParam.intValue();
        if (limit <= 0) throw ErrorCodes.invalidParams("parameter '" + path + "' must be a positive integer");
        if (limit > maxLimit) limit = maxLimit;
        return limit;
    }

    public static int parseCursor(String cursor, String path) {
        if (cursor == null || cursor.isEmpty()) {
            throw ErrorCodes.invalidParams("parameter '" + path + "' must be a non-negative integer");
        }
        for (int i = 0; i < cursor.length(); i++) {
            char ch = cursor.charAt(i);
            if (ch < '0' || ch > '9') {
                throw ErrorCodes.invalidParams("parameter '" + path + "' must be a non-negative integer");
            }
        }
        try {
            long value = Long.parseLong(cursor);
            if (value > Integer.MAX_VALUE) {
                throw ErrorCodes.invalidParams("parameter '" + path + "' must be a non-negative integer");
            }
            return (int) value;
        } catch (NumberFormatException ex) {
            throw ErrorCodes.invalidParams("parameter '" + path + "' must be a non-negative integer");
        }
    }
}
