package com.koracan.tea.craft;

import java.util.concurrent.ConcurrentHashMap;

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

    private static final ConcurrentHashMap<String, String> NO_NBT_DISPLAY_CACHE = new ConcurrentHashMap<String, String>();
    private static final ConcurrentHashMap<String, ItemStackData> NO_NBT_STACK_CACHE = new ConcurrentHashMap<String, ItemStackData>();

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

    /** Lightweight item/meta pattern for recipe inputs; skips display name and NBT work. */
    public static ItemPattern patternOf(ItemStack stack, boolean inputMeta) {
        if (stack == null) return null;
        Item item = stack.getItem();
        if (item == null) return null;
        String name = registryName(item);
        if (name.isEmpty()) return null;
        int meta = stack.getItemDamage();
        if (inputMeta && meta == 32767) meta = ItemPattern.WILDCARD_META;
        return new ItemPattern(name, meta);
    }

    /** Lightweight item/meta data for ore member comparisons; skips display name and NBT work. */
    public static ItemStackData identity(ItemStack stack, boolean inputMeta) {
        if (stack == null) return null;
        Item item = stack.getItem();
        if (item == null) return null;
        String name = registryName(item);
        if (name.isEmpty()) return null;
        int meta = stack.getItemDamage();
        if (inputMeta && meta == 32767) meta = ItemPattern.WILDCARD_META;
        return new ItemStackData(name, meta, 1, "", null, "");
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
        JsonObject nbt = null;
        String digest = "";
        NBTTagCompound tag = null;
        try {
            tag = stack.getTagCompound();
            if (tag != null && !tag.hasNoTags()) {
                nbt = CraftNbtCodec.toJson(tag);
                digest = CraftNbtCodec.digest(nbt);
            }
        } catch (Throwable ignored) {
            nbt = null;
            digest = "";
        }
        if (tag == null || tag.hasNoTags()) {
            String stackKey = name + '\0'
                + stack.getItemDamage()
                + '\0'
                + (inputMeta ? '1' : '0')
                + '\0'
                + stack.stackSize;
            ItemStackData cachedStack = NO_NBT_STACK_CACHE.get(stackKey);
            if (cachedStack != null) return cachedStack;
            String display = displayFor(name, stack);
            ItemStackData data = new ItemStackData(name, meta, stack.stackSize, display, null, "");
            ItemStackData existing = NO_NBT_STACK_CACHE.putIfAbsent(stackKey, data);
            return existing == null ? data : existing;
        }
        String display = displayFor(name, stack);
        return new ItemStackData(name, meta, stack.stackSize, display, nbt, digest);
    }

    private static String displayFor(String name, ItemStack stack) {
        String key = name + '\0' + stack.getItemDamage();
        String cached = NO_NBT_DISPLAY_CACHE.get(key);
        if (cached != null) return cached;
        String computed = safeDisplay(stack);
        String existing = NO_NBT_DISPLAY_CACHE.putIfAbsent(key, computed);
        return existing == null ? computed : existing;
    }

    private static String safeDisplay(ItemStack stack) {
        String display = "";
        try {
            display = stack.getDisplayName();
        } catch (Throwable ignored) {}
        return display == null ? "" : display;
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
