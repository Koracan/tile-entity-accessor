package com.koracan.tea.model;

/**
 * Optional lookup into the live Minecraft item registry. Used to resolve exact registry names (and
 * {@code item@meta}) even when the NEI item panel CSV has no row for that identity (for example items hidden or
 * collapsed in the NEI item panel, or non-zero metadata variants of collapsed entries).
 */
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

    /** Returns the canonical registry name when {@code item} is registered, or null. */
    String canonicalName(String item);

    /** Returns the server-side (English) display name for the item/meta, or an empty string. */
    String displayName(String item, int meta);
}
