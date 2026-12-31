package com.koracan.tea.model;

/**
 * Typed identity of a Minecraft item: always holds the canonical registry name internally. Alias expansion and
 * abbreviation happen only at the external seam via {@link #fromExternal(String)} and {@link #externalId()}.
 */
public final class ItemId implements Comparable<ItemId> {

    public static final ItemId EMPTY = new ItemId("");

    private final String registryName;

    private ItemId(String registryName) {
        this.registryName = registryName == null ? "" : registryName;
    }

    /** Internal factory: stores the canonical full registry name. An external alias is expanded for safety. */
    public static ItemId of(String registryName) {
        if (registryName == null || registryName.isEmpty()) return EMPTY;
        return new ItemId(ItemAliases.expandItem(registryName));
    }

    /** External boundary factory: accepts the public alias or the full registry name. */
    public static ItemId fromExternal(String externalItem) {
        return of(externalItem);
    }

    /** Canonical registry name for Java/Minecraft internals and internal keys. */
    public String registryName() {
        return registryName;
    }

    /** Public protocol id (abbreviated) for JSON, messages and other external output. */
    public String externalId() {
        return ItemAliases.abbreviate(registryName);
    }

    /** Public protocol id with optional {@code @meta} suffix. */
    public String externalId(int meta) {
        return ItemAliases.format(registryName, meta);
    }

    public boolean isEmpty() {
        return registryName.isEmpty();
    }

    @Override
    public int compareTo(ItemId other) {
        if (other == null) return 1;
        return registryName.compareTo(other.registryName);
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (!(o instanceof ItemId)) return false;
        return registryName.equals(((ItemId) o).registryName);
    }

    @Override
    public int hashCode() {
        return registryName.hashCode();
    }

    /** External rendering by default so protocol messages never leak the full registry name. */
    @Override
    public String toString() {
        return externalId();
    }
}
