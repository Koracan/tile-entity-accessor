package com.koracan.tea.ae;

import com.koracan.tea.model.ItemLookup;
import com.koracan.tea.model.ItemNameIndex;
import com.koracan.tea.model.ItemRegistryLookup;
import com.koracan.tea.model.OreDictionaryLookup;

public final class TestLookups {

    private TestLookups() {}

    public static ItemLookup permissive() {
        return new ItemLookup(ItemNameIndex.empty(), OreDictionaryLookup.NONE, new ItemRegistryLookup() {

            @Override
            public String canonicalName(String item) {
                return item == null || item.isEmpty() ? null : item;
            }

            @Override
            public String displayName(String item, int meta) {
                return "";
            }
        });
    }
}
