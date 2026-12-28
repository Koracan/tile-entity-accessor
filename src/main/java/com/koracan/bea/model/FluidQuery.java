package com.koracan.bea.model;

import java.util.Locale;

/** String based fluid filter used by transfer and search helpers. */
public final class FluidQuery {

    private FluidQuery() {}

    /**
     * Matches when query equals the Forge fluid name (case-insensitive) or is contained in the display name
     * (case-insensitive). A null or empty query matches every fluid.
     */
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
