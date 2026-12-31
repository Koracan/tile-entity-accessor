package com.koracan.tea.model;

/**
 * Typed external item query string (registry id or alias with optional {@code @meta}, English display name, Chinese
 * display name, or ore dictionary name). The alias is expanded once at construction; Java code compares against
 * canonical names, and {@link #external()} abbreviates registry names when echoing the query back to clients.
 */
public final class ItemQueryText {

    private static final ItemQueryText EMPTY = new ItemQueryText("");

    private final String raw;
    private final String expanded;

    private ItemQueryText(String raw) {
        this.raw = raw == null ? "" : raw;
        String expanded = ItemAliases.expandQuery(this.raw);
        this.expanded = expanded == null ? "" : expanded;
    }

    public static ItemQueryText of(String externalQuery) {
        if (externalQuery == null || externalQuery.isEmpty()) return EMPTY;
        return new ItemQueryText(externalQuery);
    }

    public static ItemQueryText empty() {
        return EMPTY;
    }

    /** Internal canonical query text (aliases expanded to full registry names). */
    public String expanded() {
        return expanded;
    }

    /** External query text with canonical registry names abbreviated back to public aliases. */
    public String external() {
        return ItemAliases.abbreviateQuery(expanded);
    }

    public String raw() {
        return raw;
    }

    public boolean isEmpty() {
        return expanded.isEmpty();
    }

    @Override
    public String toString() {
        return external();
    }
}
