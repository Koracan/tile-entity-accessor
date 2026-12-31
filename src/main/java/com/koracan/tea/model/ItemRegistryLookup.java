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
}
