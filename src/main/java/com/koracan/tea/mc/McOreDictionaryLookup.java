package com.koracan.tea.mc;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeSet;
import java.util.concurrent.ConcurrentHashMap;

import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraftforge.oredict.OreDictionary;

import com.koracan.tea.model.ItemStackData;
import com.koracan.tea.model.OreDictionaryLookup;

/** Live Forge OreDictionary lookup used for recipe conversion, planning and item queries. */
public final class McOreDictionaryLookup implements OreDictionaryLookup {

    public static final McOreDictionaryLookup INSTANCE = new McOreDictionaryLookup();

    private final ConcurrentHashMap<String, List<String>> oreNamesCache = new ConcurrentHashMap<String, List<String>>();
    private final ConcurrentHashMap<String, List<ItemStackData>> oresCache = new ConcurrentHashMap<String, List<ItemStackData>>();
    private volatile Map<String, String> canonicalNames;
    private volatile int canonicalCount = -1;

    private McOreDictionaryLookup() {}

    @Override
    public List<String> oreNames(String item, int meta) {
        if (item == null || item.isEmpty()) return Collections.emptyList();
        String key = item + "@" + meta;
        List<String> cached = oreNamesCache.get(key);
        if (cached != null) return cached;
        TreeSet<String> names = new TreeSet<String>();
        if (meta < 0) {
            String[] all = safeOreNames();
            for (String name : all) {
                for (ItemStackData member : ores(name)) {
                    if (member != null && item.equals(member.item)) {
                        names.add(name);
                        break;
                    }
                }
            }
        } else {
            ItemStack stack = createStack(item, meta);
            if (stack != null) {
                try {
                    int[] ids = OreDictionary.getOreIDs(stack);
                    if (ids != null) {
                        for (int id : ids) {
                            String name = OreDictionary.getOreName(id);
                            if (name != null && !name.isEmpty() && !"Unknown".equals(name)) names.add(name);
                        }
                    }
                } catch (RuntimeException | LinkageError ignored) {
                    // Broken item registrations simply have no ore names.
                }
            }
        }
        List<String> computed = Collections.unmodifiableList(new ArrayList<String>(names));
        oreNamesCache.putIfAbsent(key, computed);
        return computed;
    }

    @Override
    public List<ItemStackData> ores(String oreName) {
        if (oreName == null || oreName.isEmpty()) return Collections.emptyList();
        List<ItemStackData> cached = oresCache.get(oreName);
        if (cached != null) return cached;
        List<ItemStack> stacks;
        try {
            if (!OreDictionary.doesOreNameExist(oreName)) return Collections.emptyList();
            stacks = OreDictionary.getOres(oreName);
        } catch (RuntimeException | LinkageError ignored) {
            return Collections.emptyList();
        }
        if (stacks == null || stacks.isEmpty()) {
            List<ItemStackData> empty = Collections.emptyList();
            oresCache.putIfAbsent(oreName, empty);
            return empty;
        }
        List<ItemStackData> out = new ArrayList<ItemStackData>();
        for (ItemStack stack : stacks) {
            if (stack == null || stack.getItem() == null) continue;
            ItemStackData data = McItemCodec.toData(stack);
            if (data == null || data.item.isEmpty()) continue;
            int meta = data.meta == OreDictionary.WILDCARD_VALUE ? -1 : data.meta;
            out.add(new ItemStackData(data.item, meta, 1, data.display, data.nbt, data.nbtDigest));
        }
        List<ItemStackData> computed = Collections.unmodifiableList(out);
        oresCache.putIfAbsent(oreName, computed);
        return computed;
    }

    @Override
    public List<String> allOreNames() {
        String[] names = safeOreNames();
        if (names.length == 0) return Collections.emptyList();
        return Collections.unmodifiableList(Arrays.asList(names));
    }

    @Override
    public String canonicalOreName(String query) {
        if (query == null || query.isEmpty()) return null;
        String[] names = safeOreNames();
        Map<String, String> map = canonicalNames;
        if (map == null || names.length != canonicalCount) {
            Map<String, String> built = new HashMap<String, String>();
            for (String name : names) {
                if (name == null || name.isEmpty()) continue;
                String lower = name.toLowerCase(Locale.ROOT);
                if (!built.containsKey(lower)) built.put(lower, name);
            }
            canonicalNames = built;
            canonicalCount = names.length;
            map = built;
        }
        return map.get(query.toLowerCase(Locale.ROOT));
    }

    @Override
    public boolean matchesOre(String oreName, String item, int meta) {
        if (oreName == null || oreName.isEmpty() || item == null || item.isEmpty()) return false;
        if (meta >= 0) return oreNames(item, meta).contains(oreName);
        return OreDictionaryLookup.super.matchesOre(oreName, item, meta);
    }

    private static String[] safeOreNames() {
        try {
            String[] names = OreDictionary.getOreNames();
            return names == null ? new String[0] : names;
        } catch (RuntimeException | LinkageError ignored) {
            return new String[0];
        }
    }

    private static ItemStack createStack(String item, int meta) {
        try {
            if (Item.itemRegistry == null) return null;
            Object obj = Item.itemRegistry.getObject(item);
            if (!(obj instanceof Item)) return null;
            return new ItemStack((Item) obj, 1, meta);
        } catch (RuntimeException | LinkageError ignored) {
            return null;
        }
    }
}
