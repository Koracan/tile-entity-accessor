package com.koracan.tea.ae;

import com.koracan.tea.model.ErrorCodes;
import com.koracan.tea.model.Pos;
import com.koracan.tea.rpc.Params;

public final class AeTopologyParams {

    private AeTopologyParams() {}

    public static int parseLimit(Integer limitParam) {
        return AeRequestParams
            .parseLimit(limitParam, AeTopologyQuery.DEFAULT_LIMIT, AeTopologyQuery.MAX_LIMIT, "limit");
    }

    public static int parseCursor(String cursor) {
        return AeRequestParams.parseCursor(cursor, "cursor");
    }

    public static AeTopologyScope parseScope(Params scope) {
        if (scope == null) return AeTopologyScope.all();
        boolean hasBox = scope.has("box");
        boolean hasAround = scope.has("around");
        boolean hasFrom = scope.has("from");
        int count = (hasBox ? 1 : 0) + (hasAround ? 1 : 0) + (hasFrom ? 1 : 0);
        if (count != 1) {
            throw ErrorCodes.invalidParams("parameter 'scope' must specify exactly one of 'box', 'around' or 'from'");
        }
        if (hasBox) {
            Params box = scope.requireObject("box");
            DimBox dimBox = AeRequestParams.parseBox(box, "scope.box");
            return AeTopologyScope.box(dimBox);
        }
        if (hasAround) {
            Params around = scope.requireObject("around");
            Pos pos = AeRequestParams.parsePos(around.requireObject("pos"));
            Integer radius = around.optionalInt("radius");
            Integer hops = around.optionalInt("hops");
            if (radius == null && hops == null) {
                throw ErrorCodes.invalidParams("parameter 'scope.around' must specify 'radius' or 'hops'");
            }
            if (radius != null && radius.intValue() < 0) {
                throw ErrorCodes.invalidParams("parameter 'scope.around.radius' must be >= 0");
            }
            if (hops != null && hops.intValue() < 0) {
                throw ErrorCodes.invalidParams("parameter 'scope.around.hops' must be >= 0");
            }
            return AeTopologyScope.around(pos, radius, hops);
        }
        Params from = scope.requireObject("from");
        String node = from.requireNonEmptyString("node");
        int hops = from.requireInt("hops");
        if (hops < 0) throw ErrorCodes.invalidParams("parameter 'scope.from.hops' must be >= 0");
        return AeTopologyScope.from(node, hops);
    }

    public static AeTopologyFilter parseFilter(Params filter) {
        if (filter == null) return AeTopologyFilter.none();
        String type = filter.optionalString("type");
        String name = filter.optionalString("name");
        Boolean active = filter.has("active") ? Boolean.valueOf(filter.optionalBoolean("active", false)) : null;
        Boolean meetsChannel = filter.has("meetsChannel")
            ? Boolean.valueOf(filter.optionalBoolean("meetsChannel", false))
            : null;
        return new AeTopologyFilter(type, name, active, meetsChannel);
    }
}
