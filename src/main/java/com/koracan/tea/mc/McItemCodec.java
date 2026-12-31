package com.koracan.tea.mc;

import java.util.concurrent.ConcurrentHashMap;

import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;

import com.google.gson.JsonObject;
import com.koracan.tea.TeaMod;
import com.koracan.tea.model.ItemId;
import com.koracan.tea.model.ItemStackData;

public final class McItemCodec {

    private static final ConcurrentHashMap<String, String> NO_NBT_DISPLAY_CACHE = new ConcurrentHashMap<String, String>();
    private static final ConcurrentHashMap<Item, String> ITEM_NAME_CACHE = new ConcurrentHashMap<Item, String>();

    private McItemCodec() {}

    public static ItemStackData toData(ItemStack stack) {
        return toData(stack, true);
    }

    public static ItemStackData toData(ItemStack stack, boolean includeNbt) {
        if (stack == null) return null;
        Item item = stack.getItem();
        if (item == null) return null;
        String name = registryName(item);
        JsonObject nbtJson = null;
        String digest = "";
        NBTTagCompound tag = stack.getTagCompound();
        boolean tagged = tag != null;
        if (tagged) {
            digest = NbtJson.digest(tag);
            if (includeNbt) nbtJson = NbtJson.toJson(tag);
        }
        String display;
        if (tag == null || tag.hasNoTags()) {
            String key = name + "\u0000" + stack.getItemDamage();
            String cached = NO_NBT_DISPLAY_CACHE.get(key);
            if (cached == null) {
                String computed = safeDisplay(stack);
                String existing = NO_NBT_DISPLAY_CACHE.putIfAbsent(key, computed);
                cached = existing == null ? computed : existing;
            }
            display = cached;
        } else {
            display = safeDisplay(stack);
        }
        return new ItemStackData(
            ItemId.of(name),
            stack.getItemDamage(),
            stack.stackSize,
            display,
            nbtJson,
            digest,
            tagged);
    }

    public static ItemStackData toDataLight(ItemStack stack) {
        if (stack == null) return null;
        Item item = stack.getItem();
        if (item == null) return null;
        String name = registryName(item);
        NBTTagCompound tag = stack.getTagCompound();
        boolean tagged = tag != null;
        String display;
        if (tag == null || tag.hasNoTags()) {
            String key = name + "\u0000" + stack.getItemDamage();
            String cached = NO_NBT_DISPLAY_CACHE.get(key);
            if (cached == null) {
                String computed = safeDisplay(stack);
                String existing = NO_NBT_DISPLAY_CACHE.putIfAbsent(key, computed);
                cached = existing == null ? computed : existing;
            }
            display = cached;
        } else {
            display = safeDisplay(stack);
        }
        return new ItemStackData(ItemId.of(name), stack.getItemDamage(), stack.stackSize, display, null, "", tagged);
    }

    private static String registryName(Item item) {
        String cached = ITEM_NAME_CACHE.get(item);
        if (cached != null) return cached;
        String name;
        try {
            name = Item.itemRegistry == null ? null : Item.itemRegistry.getNameForObject(item);
        } catch (RuntimeException ex) {
            name = null;
        }
        if (name == null) name = "";
        String existing = ITEM_NAME_CACHE.putIfAbsent(item, name);
        return existing == null ? name : existing;
    }

    private static String safeDisplay(ItemStack stack) {
        String display = "";
        try {
            String d = stack.getDisplayName();
            if (d != null) display = d;
        } catch (RuntimeException e) {
            TeaMod.LOG.debug("item codec: failed to read item display name", e);
        }
        return display;
    }

    public static ItemStack toStack(ItemStackData data) {
        if (data == null || data.count <= 0) return null;
        if (data.item == null || data.item.isEmpty()) return null;
        Object obj = Item.itemRegistry.getObject(data.item.registryName());
        if (!(obj instanceof Item)) return null;
        ItemStack stack = new ItemStack((Item) obj, data.count, data.meta);
        if (data.nbt != null) {
            NBTTagCompound tag = NbtJson.toNbt(data.nbt);
            stack.setTagCompound(tag);
        }
        return stack;
    }

    public static String digest(JsonObject nbtJson) {
        return nbtJson == null ? "" : NbtJson.digest(nbtJson);
    }
}
