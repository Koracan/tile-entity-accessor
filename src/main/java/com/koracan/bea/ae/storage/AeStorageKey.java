package com.koracan.bea.ae.storage;

import com.google.gson.JsonObject;
import com.koracan.bea.ae.AeResourceViews;
import com.koracan.bea.ae.AeStoredResource;
import com.koracan.bea.model.FluidStackData;
import com.koracan.bea.model.ItemStackData;

/**
 * Pure ResourceKey value used by the AE storage move methods: identifies one stored item (item/meta/nbtDigest) or
 * fluid (fluid name) without a count. Matching is exact against {@link AeResourceViews} keys so it agrees with the
 * shared AE resource views.
 */
public final class AeStorageKey {

    public final String kind;
    public final String item;
    public final int meta;
    public final String nbtDigest;
    public final String fluid;
    private final String key;

    private AeStorageKey(String kind, String item, int meta, String nbtDigest, String fluid, String key) {
        this.kind = kind;
        this.item = item;
        this.meta = meta;
        this.nbtDigest = nbtDigest;
        this.fluid = fluid;
        this.key = key;
    }

    public static AeStorageKey fromNormalized(JsonObject normalized) {
        if (normalized == null) throw new IllegalArgumentException("normalized key must not be null");
        String kind = normalized.get("kind")
            .getAsString();
        if ("item".equals(kind)) {
            String item = normalized.get("item")
                .getAsString();
            int meta = normalized.has("meta") ? normalized.get("meta")
                .getAsInt() : 0;
            String digest = normalized.has("nbtDigest") ? normalized.get("nbtDigest")
                .getAsString() : "";
            return ofItem(item, meta, digest);
        }
        return ofFluid(
            normalized.get("fluid")
                .getAsString());
    }

    public static AeStorageKey ofItem(String item, int meta, String nbtDigest) {
        String digest = nbtDigest == null ? "" : nbtDigest;
        String key = AeResourceViews.key(new ItemStackData(item, meta, 1, "", null, digest));
        return new AeStorageKey("item", item, meta, digest, null, key);
    }

    public static AeStorageKey ofFluid(String fluid) {
        String key = AeResourceViews.key(new FluidStackData(fluid, 1));
        return new AeStorageKey("fluid", null, 0, "", fluid, key);
    }

    public boolean isItem() {
        return "item".equals(kind);
    }

    public boolean isFluid() {
        return "fluid".equals(kind);
    }

    public String key() {
        return key;
    }

    public boolean matches(ItemStackData data) {
        if (!isItem() || data == null) return false;
        String digest = data.nbtDigest == null ? "" : data.nbtDigest;
        return item.equals(data.item) && meta == data.meta && nbtDigest.equals(digest);
    }

    public boolean matches(FluidStackData data) {
        if (!isFluid() || data == null) return false;
        return fluid.equals(data.fluid);
    }

    public boolean matches(AeStoredResource resource) {
        if (resource == null) return false;
        if (isItem()) return resource.isItem() && matches(resource.item);
        if (isFluid()) return resource.isFluid() && matches(resource.fluid);
        return false;
    }
}
