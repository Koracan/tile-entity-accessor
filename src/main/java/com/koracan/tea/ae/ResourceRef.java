package com.koracan.tea.ae;

import com.koracan.tea.model.FluidStackData;
import com.koracan.tea.model.ItemId;
import com.koracan.tea.model.ItemStackData;

public final class ResourceRef {

    public final String kind;
    public final ItemId item;
    public final int meta;
    public final String nbtDigest;
    public final String fluid;
    private final String key;

    private ResourceRef(String kind, ItemId item, int meta, String nbtDigest, String fluid) {
        this.kind = kind;
        this.item = item == null ? ItemId.EMPTY : item;
        this.meta = meta;
        this.nbtDigest = nbtDigest == null ? "" : nbtDigest;
        this.fluid = fluid == null ? "" : fluid;
        this.key = "item".equals(kind) ? itemKey(this.item, this.meta, this.nbtDigest) : fluidKey(this.fluid);
    }

    public static ResourceRef item(ItemId item, int meta, String nbtDigest) {
        return new ResourceRef("item", item, meta, nbtDigest, null);
    }

    public static ResourceRef item(String externalItem, int meta, String nbtDigest) {
        return item(ItemId.fromExternal(externalItem), meta, nbtDigest);
    }

    public static ResourceRef fluid(String fluid) {
        return new ResourceRef("fluid", null, 0, "", fluid);
    }

    public static String itemKey(ItemId item, int meta, String nbtDigest) {
        String digest = nbtDigest == null ? "" : nbtDigest;
        return (item == null ? "" : item.registryName()) + "\u0000" + meta + "\u0000" + digest;
    }

    public static String itemKey(String externalItem, int meta, String nbtDigest) {
        return itemKey(ItemId.fromExternal(externalItem), meta, nbtDigest);
    }

    public static String fluidKey(String fluid) {
        return fluid == null ? "" : fluid;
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

    public boolean matches(ResourceStack stack) {
        if (stack == null) return false;
        if (isItem()) return stack.isItem() && item.equals(stack.item)
            && meta == stack.meta
            && nbtDigest.equals(stack.nbtDigest == null ? "" : stack.nbtDigest);
        return stack.isFluid() && fluid.equals(stack.fluid);
    }
}
