package com.koracan.tea.model;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;

/**
 * Protocol-facing short aliases for long item registry names. Aliases start with ':' so they cannot collide with
 * Minecraft registry names. This mapping is only applied at the protocol seam by {@link ItemId} and
 * {@link ItemQueryText}: the Java model always carries canonical registry names.
 */
final class ItemAliases {

    static final String GMI = ":gmi";
    static final String GMI_ITEM = "gregtech:gt.metaitem.01";

    private static final Map<String, String> ALIAS_TO_ITEM;
    private static final Map<String, String> ITEM_TO_ALIAS;

    static {
        Map<String, String> aliases = new LinkedHashMap<String, String>();
        aliases.put(GMI, GMI_ITEM);
        ALIAS_TO_ITEM = Collections.unmodifiableMap(aliases);
        Map<String, String> reverse = new LinkedHashMap<String, String>();
        for (Map.Entry<String, String> entry : ALIAS_TO_ITEM.entrySet()) {
            reverse.put(entry.getValue(), entry.getKey());
        }
        ITEM_TO_ALIAS = Collections.unmodifiableMap(reverse);
    }

    private ItemAliases() {}

    /** Expands an exact item id alias (":gmi") to its registry name; returns other strings unchanged. */
    static String expandItem(String item) {
        if (item == null) return null;
        String target = ALIAS_TO_ITEM.get(item.toLowerCase(Locale.ROOT));
        return target == null ? item : target;
    }

    /**
     * Expands an alias in an item query string, including an optional {@code @meta} suffix (":gmi@11305"). Display
     * names and canonical registry queries are returned unchanged.
     */
    static String expandQuery(String query) {
        if (query == null || query.isEmpty()) return query;
        String lower = query.toLowerCase(Locale.ROOT);
        for (Map.Entry<String, String> entry : ALIAS_TO_ITEM.entrySet()) {
            String alias = entry.getKey();
            if (lower.equals(alias)) return entry.getValue();
            if (lower.startsWith(alias + "@")) return entry.getValue() + query.substring(alias.length());
        }
        return query;
    }

    /** Abbreviates an exact registry name to its public alias; returns other strings unchanged. */
    static String abbreviate(String item) {
        if (item == null) return null;
        String alias = ITEM_TO_ALIAS.get(item);
        return alias == null ? item : alias;
    }

    /** Abbreviates {@code registryName} or {@code registryName@meta} for external messages and JSON. */
    static String abbreviateQuery(String query) {
        if (query == null || query.isEmpty()) return query;
        for (Map.Entry<String, String> entry : ITEM_TO_ALIAS.entrySet()) {
            String item = entry.getKey();
            if (query.equals(item)) return entry.getValue();
            if (query.startsWith(item + "@")) return entry.getValue() + query.substring(item.length());
        }
        return query;
    }

    /** Abbreviated item id with optional {@code @meta} suffix for external messages and JSON. */
    static String format(String item, int meta) {
        String id = abbreviate(item);
        if (id == null) id = "";
        return meta == 0 ? id : id + "@" + meta;
    }
}
