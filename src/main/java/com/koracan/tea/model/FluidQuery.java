package com.koracan.tea.model;

import java.util.Locale;

public final class FluidQuery {

    private FluidQuery() {}

    public static boolean matches(FluidStackData stack, String query) {
        if (query == null || query.isEmpty()) return true;
        if (stack == null) return false;
        String q = query.toLowerCase(Locale.ROOT);
        if (stack.fluid.toLowerCase(Locale.ROOT)
            .equals(q)) return true;
        String d = stack.display.toLowerCase(Locale.ROOT);
        if (!d.isEmpty() && d.contains(q)) return true;
        return false;
    }
}
