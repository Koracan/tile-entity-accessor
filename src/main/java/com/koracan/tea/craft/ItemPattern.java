package com.koracan.tea.craft;

import com.koracan.tea.model.ItemStackData;
import com.koracan.tea.model.OreDictionaryLookup;

/**
 * Recipe ingredient option matcher: either an exact item identity (registry name plus meta, where meta {@code -1}
 * matches any meta) or an ore dictionary name.
 */
public final class ItemPattern {

    /** Wildcard meta value. */
    public static final int WILDCARD_META = -1;

    public final String item;
    /** Expected meta, or {@link #WILDCARD_META} to match any meta. */
    public final int meta;
    /** Ore dictionary name, or null for an exact item pattern. */
    public final String ore;

    public ItemPattern(String item, int meta) {
        if (item == null || item.isEmpty()) throw new IllegalArgumentException("item must not be empty");
        this.item = item;
        this.meta = meta;
        this.ore = null;
    }

    private ItemPattern(String ore) {
        if (ore == null || ore.isEmpty()) throw new IllegalArgumentException("ore must not be empty");
        this.item = "";
        this.meta = 0;
        this.ore = ore;
    }

    public static ItemPattern of(String item, int meta) {
        return new ItemPattern(item, meta);
    }

    /** Creates an ore dictionary ingredient pattern. */
    public static ItemPattern ore(String oreName) {
        return new ItemPattern(oreName);
    }

    public boolean isOre() {
        return ore != null;
    }

    public boolean matches(ItemStackData stack) {
        if (stack == null) return false;
        if (ore != null) return OreDictionaryLookup.current()
            .matchesOre(ore, stack.item, stack.meta);
        if (!item.equals(stack.item)) return false;
        return meta == WILDCARD_META || meta == stack.meta;
    }

    public String key() {
        return ore != null ? "ore:" + ore : item + "@" + meta;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (!(o instanceof ItemPattern)) return false;
        ItemPattern p = (ItemPattern) o;
        if (meta != p.meta || !item.equals(p.item)) return false;
        return ore == null ? p.ore == null : ore.equals(p.ore);
    }

    @Override
    public int hashCode() {
        int result = 31 * item.hashCode() + meta;
        return 31 * result + (ore == null ? 0 : ore.hashCode());
    }

    @Override
    public String toString() {
        if (ore != null) return "ore:" + ore;
        return meta == WILDCARD_META ? item : item + "@" + meta;
    }
}
