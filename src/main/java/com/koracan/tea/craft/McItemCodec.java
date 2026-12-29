package com.koracan.tea.craft;

import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;

import com.google.gson.JsonObject;
import com.koracan.tea.model.ItemStackData;

/**
 * Craft-package local ItemStack &lt;-&gt; ItemStackData conversion. Deliberately independent of the mc package (ticket
 * 02) to keep the craft package buildable and testable on its own.
 */
public final class McItemCodec {

    private McItemCodec() {}

    public static String registryName(Item item) {
        if (item == null) return "";
        try {
            String name = Item.itemRegistry.getNameForObject(item);
            return name == null ? "" : name;
        } catch (Throwable t) {
            return "";
        }
    }

    public static ItemStackData fromStack(ItemStack stack) {
        return fromStack(stack, false);
    }

    /**
     * Converts a stack to ItemStackData. When {@code inputMeta} is true, meta 32767 (ore dictionary wildcard) is
     * normalised to -1.
     */
    public static ItemStackData fromStack(ItemStack stack, boolean inputMeta) {
        if (stack == null) return null;
        Item item = stack.getItem();
        if (item == null) return null;
        String name = registryName(item);
        if (name.isEmpty()) return null;
        int meta = stack.getItemDamage();
        if (inputMeta && meta == 32767) meta = ItemPattern.WILDCARD_META;
        String display = "";
        try {
            display = stack.getDisplayName();
        } catch (Throwable ignored) {}
        if (display == null) display = "";
        JsonObject nbt = null;
        String digest = "";
        try {
            NBTTagCompound tag = stack.getTagCompound();
            if (tag != null && !tag.hasNoTags()) {
                nbt = CraftNbtCodec.toJson(tag);
                digest = CraftNbtCodec.digest(nbt);
            }
        } catch (Throwable ignored) {
            nbt = null;
            digest = "";
        }
        return new ItemStackData(name, meta, stack.stackSize, display, nbt, digest);
    }

    public static ItemStack toStack(ItemStackData data) {
        if (data == null || data.item.isEmpty() || data.count <= 0) return null;
        try {
            Object obj = Item.itemRegistry.getObject(data.item);
            if (!(obj instanceof Item)) return null;
            int meta = data.meta < 0 ? 0 : data.meta;
            ItemStack stack = new ItemStack((Item) obj, data.count, meta);
            if (data.nbt != null) {
                NBTTagCompound tag = CraftNbtCodec.fromJson(data.nbt);
                if (tag != null) stack.setTagCompound(tag);
            }
            return stack;
        } catch (Throwable t) {
            return null;
        }
    }
}
