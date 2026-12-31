package com.koracan.tea.craft;

import com.koracan.tea.model.ErrorCodes;
import com.koracan.tea.rpc.Params;

final class CraftParams {

    private CraftParams() {}

    static String requiredNonBlank(Params params, String name) {
        String value = params.requireString(name);
        if (value.trim()
            .isEmpty()) {
            throw ErrorCodes.invalidParams("parameter '" + name + "' must not be empty");
        }
        return value;
    }

    static String optionalNonBlank(Params params, String name) {
        String value = params.optionalString(name);
        if (value != null && value.trim()
            .isEmpty()) {
            throw ErrorCodes.invalidParams("parameter '" + name + "' must not be empty");
        }
        return value;
    }

    static int requiredPositiveInt(Params params, String name) {
        int value = params.requireInt(name);
        if (value <= 0) {
            throw ErrorCodes.invalidParams("parameter '" + name + "' must be a positive integer");
        }
        return value;
    }

    static Integer optionalNonNegativeInt(Params params, String name) {
        Integer value = params.optionalInt(name);
        if (value != null && value.intValue() < 0) {
            throw ErrorCodes.invalidParams("parameter '" + name + "' must be a non-negative integer");
        }
        return value;
    }
}
