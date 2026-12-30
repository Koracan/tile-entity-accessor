package com.koracan.tea.mc;

import java.util.concurrent.ConcurrentHashMap;

import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;

import com.google.gson.JsonObject;
import com.koracan.tea.model.ItemStackData;

/** Converts between live Minecraft {@link ItemStack}s and the pure-data {@link ItemStackData} model. */
public final class McItemCodec {

    private static final ConcurrentHashMap<String, String> NO_NBT_DISPLAY_CACHE = new ConcurrentHashMap<String, String>();

    private McItemCodec() {}

    /** Converts a live stack to data. Returns null for null/invalid stacks. */
    public static ItemStackData toData(ItemStack stack) {
        if (stack == null) return null;
        Item item = stack.getItem();
        if (item == null) return null;
        String name = Item.itemRegistry.getNameForObject(item);
        if (name == null) name = "";
        JsonObject nbtJson = null;
        String digest = "";
        NBTTagCompound tag = stack.getTagCompound();
        if (tag != null) {
            nbtJson = NbtJson.toJson(tag);
            digest = NbtJson.digest(nbtJson);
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
        return new ItemStackData(name, stack.getItemDamage(), stack.stackSize, display, nbtJson, digest);
    }

    private static String safeDisplay(ItemStack stack) {
        String display = "";
        try {
            String d = stack.getDisplayName();
            if (d != null) display = d;
        } catch (RuntimeException ignored) {
            // Display name resolution can fail for broken modded stacks; the stack is still usable.
        }
        return display;
    }

    /**
     * Builds a fresh {@link ItemStack} from data, copying NBT. Returns null when the stack is empty (count &lt;= 0) or
     * the registry name cannot be resolved to a registered item.
     */
    public static ItemStack toStack(ItemStackData data) {
        if (data == null || data.count <= 0) return null;
        if (data.item == null || data.item.isEmpty()) return null;
        Object obj = Item.itemRegistry.getObject(data.item);
        if (!(obj instanceof Item)) return null;
        ItemStack stack = new ItemStack((Item) obj, data.count, data.meta);
        if (data.nbt != null) {
            NBTTagCompound tag = NbtJson.toNbt(data.nbt);
            stack.setTagCompound(tag);
        }
        return stack;
    }

    /** Digest for a raw NBT JSON object, or empty string when there is no NBT. */
    public static String digest(JsonObject nbtJson) {
        return nbtJson == null ? "" : NbtJson.digest(nbtJson);
    }
}
