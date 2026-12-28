package com.koracan.bea.ae;

import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;

import com.google.gson.JsonObject;
import com.koracan.bea.model.ItemStackData;

import appeng.api.storage.data.IAEItemStack;

/** Converts AE item stacks into the pure-data {@link ItemStackData} representation used by the RPC API. */
public final class AeItemConverter {

    private AeItemConverter() {}

    /** Converts a live AE item stack; returns null for null input or when the stack has no item. */
    public static ItemStackData fromAeItemStack(IAEItemStack aeStack) {
        if (aeStack == null) return null;
        return fromItemStack(aeStack.getItemStack(), aeStack.getStackSize());
    }

    /**
     * Converts an ItemStack plus an explicit stack size (AE tracks counts as 64-bit values) into ItemStackData.
     * Public/testable without depending on AE types.
     */
    public static ItemStackData fromItemStack(ItemStack stack, long stackSize) {
        if (stack == null) return null;

        String registryName = null;
        try {
            registryName = Item.itemRegistry == null ? null : Item.itemRegistry.getNameForObject(stack.getItem());
        } catch (RuntimeException e) {
            registryName = null;
        }
        if (registryName == null) registryName = "";

        int meta;
        try {
            meta = stack.getItemDamage();
        } catch (RuntimeException e) {
            meta = 0;
        }
        String display;
        try {
            display = stack.getDisplayName();
        } catch (RuntimeException e) {
            display = "";
        }
        NBTTagCompound tag;
        try {
            tag = stack.getTagCompound();
        } catch (RuntimeException e) {
            tag = null;
        }
        return fromFields(registryName, meta, stackSize, display, tag);
    }

    /** Pure conversion path, testable without a Minecraft world. */
    public static ItemStackData fromFields(String item, int meta, long count, String display, NBTTagCompound tag) {
        JsonObject nbt = null;
        String digest = "";
        if (tag != null) {
            nbt = AeNbtJson.toJson(tag);
            digest = AeNbtJson.digest(nbt);
        }
        return new ItemStackData(item, meta, clampCount(count), display, nbt, digest);
    }

    /** AE stack sizes are 64-bit; StackView counts are ints, so clamp with saturation. */
    public static int clampCount(long count) {
        if (count <= 0) return 0;
        if (count > Integer.MAX_VALUE) return Integer.MAX_VALUE;
        return (int) count;
    }
}
