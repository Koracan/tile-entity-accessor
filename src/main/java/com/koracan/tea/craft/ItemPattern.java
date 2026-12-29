package com.koracan.tea.craft;

import com.koracan.tea.model.ItemStackData;

/** Item identity matcher: registry name plus meta, where meta {@code -1} matches any meta. */
public final class ItemPattern {

    /** Wildcard meta value. */
    public static final int WILDCARD_META = -1;

    public final String item;
    /** Expected meta, or {@link #WILDCARD_META} to match any meta. */
    public final int meta;

    public ItemPattern(String item, int meta) {
        if (item == null || item.isEmpty()) throw new IllegalArgumentException("item must not be empty");
        this.item = item;
        this.meta = meta;
    }

    public static ItemPattern of(String item, int meta) {
        return new ItemPattern(item, meta);
    }

    public boolean matches(ItemStackData stack) {
        if (stack == null) return false;
        if (!item.equals(stack.item)) return false;
        return meta == WILDCARD_META || meta == stack.meta;
    }

    public String key() {
        return item + "@" + meta;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (!(o instanceof ItemPattern)) return false;
        ItemPattern p = (ItemPattern) o;
        return meta == p.meta && item.equals(p.item);
    }

    @Override
    public int hashCode() {
        return 31 * item.hashCode() + meta;
    }

    @Override
    public String toString() {
        return meta == WILDCARD_META ? item : item + "@" + meta;
    }
}
