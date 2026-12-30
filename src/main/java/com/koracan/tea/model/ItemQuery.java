package com.koracan.tea.model;

/** String based item filter used by search and transfer. */
public final class ItemQuery {

    private ItemQuery() {}

    /**
     * Matches when query equals the registry name (case-insensitive), equals or is contained in the display name
     * (case-insensitive), or equals "registry@meta".
     */
    public static boolean matches(ItemStackData stack, String query) {
        if (query == null || query.isEmpty()) return true;
        if (stack == null) return false;
        String q = ItemAliases.expandQuery(query)
            .toLowerCase();
        if (stack.item.toLowerCase()
            .equals(q)) return true;
        if ((stack.item + "@" + stack.meta).toLowerCase()
            .equals(q)) return true;
        String d = stack.display.toLowerCase();
        if (!d.isEmpty() && (d.equals(q) || d.contains(q))) return true;
        if (ItemNameIndex.current()
            .matchesDisplay(stack.item, stack.meta, query)) return true;
        return false;
    }
}
