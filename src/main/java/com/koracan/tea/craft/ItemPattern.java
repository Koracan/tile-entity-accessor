package com.koracan.tea.craft;

import com.koracan.tea.model.ItemId;
import com.koracan.tea.model.ItemLookup;
import com.koracan.tea.model.ItemStackData;

public final class ItemPattern {

    public static final int WILDCARD_META = -1;

    public final ItemId item;

    public final int meta;

    public final String ore;

    public ItemPattern(ItemId item, int meta) {
        if (item == null || item.isEmpty()) throw new IllegalArgumentException("item must not be empty");
        this.item = item;
        this.meta = meta;
        this.ore = null;
    }

    /** Boundary/fixture convenience: accepts an external item id and stores its canonical full form. */
    public ItemPattern(String externalItem, int meta, Object... ignored) {
        this(ItemId.fromExternal(externalItem), meta);
    }

    private ItemPattern(String ore) {
        if (ore == null || ore.isEmpty()) throw new IllegalArgumentException("ore must not be empty");
        this.item = ItemId.EMPTY;
        this.meta = 0;
        this.ore = ore;
    }

    public static ItemPattern of(ItemId item, int meta) {
        return new ItemPattern(item, meta);
    }

    public static ItemPattern of(String externalItem, int meta) {
        return new ItemPattern(ItemId.fromExternal(externalItem), meta);
    }

    public static ItemPattern ore(String oreName) {
        return new ItemPattern(oreName);
    }

    public boolean isOre() {
        return ore != null;
    }

    public boolean matches(ItemStackData stack, ItemLookup lookup) {
        if (stack == null) return false;
        if (ore != null) return lookup.oreMatches(ore, stack.item, stack.meta);
        if (!item.equals(stack.item)) return false;
        return meta == WILDCARD_META || meta == stack.meta;
    }

    public String key() {
        return ore != null ? "ore:" + ore : item.registryName() + "@" + meta;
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
        return meta == WILDCARD_META ? item.externalId() : item.externalId(meta);
    }
}
