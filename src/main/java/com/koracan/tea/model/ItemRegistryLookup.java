package com.koracan.tea.model;

public interface ItemRegistryLookup {

    ItemRegistryLookup NONE = new ItemRegistryLookup() {

        @Override
        public String canonicalName(String item) {
            return null;
        }

        @Override
        public String displayName(String item, int meta) {
            return "";
        }
    };

    String canonicalName(String item);

    String displayName(String item, int meta);

    /** Typed adapter seam: resolves a registry-name query (alias already expanded) to a canonical item id. */
    default ItemId resolveId(ItemQueryText query) {
        if (query == null || query.isEmpty()) return null;
        String canonical = canonicalName(query.expanded());
        return canonical == null ? null : ItemId.of(canonical);
    }

    default String displayName(ItemId item, int meta) {
        return item == null ? "" : displayName(item.registryName(), meta);
    }
}
