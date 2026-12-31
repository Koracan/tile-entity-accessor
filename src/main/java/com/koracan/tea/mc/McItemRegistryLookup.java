package com.koracan.tea.mc;

import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;

import com.koracan.tea.ThrottledLog;
import com.koracan.tea.model.ItemRegistryLookup;

/** Live Minecraft item registry lookup used by {@code items.resolve} as a fallback for rows missing from the CSV. */
public final class McItemRegistryLookup implements ItemRegistryLookup {

    public static final McItemRegistryLookup INSTANCE = new McItemRegistryLookup();
    private static final ThrottledLog REGISTRY_WARN = new ThrottledLog();

    private McItemRegistryLookup() {}

    @Override
    public String canonicalName(String item) {
        if (item == null || item.isEmpty()) return null;
        try {
            if (Item.itemRegistry == null) return null;
            Object obj = Item.itemRegistry.getObject(item);
            if (!(obj instanceof Item)) return null;
            String name = Item.itemRegistry.getNameForObject(obj);
            return name == null ? item : name;
        } catch (RuntimeException | LinkageError e) {
            REGISTRY_WARN.warn("item registry: failed to resolve canonical name of " + item, e);
            return null;
        }
    }

    @Override
    public String displayName(String item, int meta) {
        try {
            if (Item.itemRegistry == null) return "";
            Object obj = Item.itemRegistry.getObject(item);
            if (!(obj instanceof Item)) return "";
            String name = new ItemStack((Item) obj, 1, meta).getDisplayName();
            return name == null ? "" : name;
        } catch (RuntimeException | LinkageError e) {
            REGISTRY_WARN.warn("item registry: failed to resolve display name of " + item, e);
            return "";
        }
    }
}
