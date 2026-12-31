package com.koracan.tea.ae;

import com.google.gson.JsonObject;
import com.koracan.tea.model.FluidStackData;
import com.koracan.tea.model.ItemId;
import com.koracan.tea.model.ItemStackData;

public final class ResourceStack {

    public final String kind;
    public final ItemId item;
    public final int meta;
    public final long count;
    public final JsonObject nbt;
    public final String nbtDigest;
    public final String fluid;
    public final String display;

    private ResourceStack(String kind, ItemId item, int meta, long count, JsonObject nbt, String nbtDigest,
        String fluid, String display) {
        this.kind = kind;
        this.item = item == null ? ItemId.EMPTY : item;
        this.meta = meta;
        this.count = count;
        this.nbt = nbt;
        this.nbtDigest = nbtDigest == null ? "" : nbtDigest;
        this.fluid = fluid == null ? "" : fluid;
        this.display = display == null ? "" : display;
    }

    public static ResourceStack item(ItemId item, int meta, long count, JsonObject nbt, String nbtDigest,
        String display) {
        return new ResourceStack("item", item, meta, count, nbt, nbtDigest, null, display);
    }

    public static ResourceStack item(String externalItem, int meta, long count, JsonObject nbt, String nbtDigest,
        String display) {
        return item(ItemId.fromExternal(externalItem), meta, count, nbt, nbtDigest, display);
    }

    public static ResourceStack fluid(String fluid, long count, String display) {
        return new ResourceStack("fluid", null, 0, count, null, "", fluid, display);
    }

    public static ResourceStack from(ItemStackData data, long count) {
        if (data == null) return null;
        return item(data.item, data.meta, count, data.nbt, data.nbtDigest, data.display);
    }

    public static ResourceStack from(FluidStackData data, long count) {
        if (data == null) return null;
        return fluid(data.fluid, count, data.display);
    }

    public boolean isItem() {
        return "item".equals(kind);
    }

    public boolean isFluid() {
        return "fluid".equals(kind);
    }

    public ResourceStack withCount(long newCount) {
        if (isItem()) return new ResourceStack(kind, item, meta, newCount, nbt, nbtDigest, null, display);
        return new ResourceStack(kind, item, meta, newCount, nbt, nbtDigest, fluid, display);
    }

    public ResourceRef ref() {
        return isItem() ? ResourceRef.item(item, meta, nbtDigest) : ResourceRef.fluid(fluid);
    }

    public String key() {
        return ref().key();
    }

    public ItemStackData itemData() {
        if (!isItem()) return null;
        int clamped = count <= 0 ? 0 : (count > Integer.MAX_VALUE ? Integer.MAX_VALUE : (int) count);
        return new ItemStackData(item, meta, clamped, display, nbt, nbtDigest);
    }

    public FluidStackData fluidData() {
        if (!isFluid()) return null;
        int clamped = count <= 0 ? 0 : (count > Integer.MAX_VALUE ? Integer.MAX_VALUE : (int) count);
        return new FluidStackData(fluid, clamped, display);
    }
}
