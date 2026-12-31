package com.koracan.tea.core;

import com.koracan.tea.model.ErrorCodes;
import com.koracan.tea.rpc.Params;

final class Paging {

    private Paging() {}

    static int parseLimit(Params params, int defaultLimit, int maxLimit) {
        Integer limitParam = params.optionalInt("limit");
        int limit = limitParam == null ? defaultLimit : limitParam.intValue();
        if (limit <= 0) throw ErrorCodes.invalidParams("parameter 'limit' must be a positive integer");
        return Math.min(limit, maxLimit);
    }

    static int parseOffset(Params params) {
        String cursor = params.optionalString("cursor");
        if (cursor == null) return 0;
        if (cursor.isEmpty()) throw invalidCursor();
        for (int i = 0; i < cursor.length(); i++) {
            char ch = cursor.charAt(i);
            if (ch < '0' || ch > '9') throw invalidCursor();
        }
        try {
            long value = Long.parseLong(cursor);
            if (value > Integer.MAX_VALUE) throw invalidCursor();
            return (int) value;
        } catch (NumberFormatException ex) {
            throw invalidCursor();
        }
    }

    private static RuntimeException invalidCursor() {
        return ErrorCodes.invalidParams("parameter 'cursor' must be a non-negative integer");
    }
}
