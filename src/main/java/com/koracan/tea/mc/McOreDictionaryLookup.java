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

import com.koracan.tea.ThrottledLog;
import com.koracan.tea.model.ItemStackData;
import com.koracan.tea.model.OreDictionaryLookup;

/** Live Forge OreDictionary lookup used for recipe conversion, planning and item queries. */
public final class McOreDictionaryLookup implements OreDictionaryLookup {

    public static final McOreDictionaryLookup INSTANCE = new McOreDictionaryLookup();
    private static final ThrottledLog ORE_WARN = new ThrottledLog();

    private final ConcurrentHashMap<String, List<String>> oreNamesCache = new ConcurrentHashMap<String, List<String>>();
    private final ConcurrentHashMap<String, List<ItemStackData>> oresCache = new ConcurrentHashMap<String, List<ItemStackData>>();
    private volatile Map<String, List<String>> anyMetaOreNames;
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
            List<String> listed = anyMetaOreNames().get(item);
            if (listed != null) names.addAll(listed);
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
                } catch (RuntimeException | LinkageError e) {
                    ORE_WARN.warn("ore lookup: failed to read ore names for " + key, e);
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
        } catch (RuntimeException | LinkageError e) {
            ORE_WARN.warn("ore lookup: failed to read ores for " + oreName, e);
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
        String lower = query.toLowerCase(Locale.ROOT);
        Map<String, String> map = canonicalNames;
        if (map != null) {
            String hit = map.get(lower);
            if (hit != null) return hit;
        }
        String[] names = safeOreNames();
        if (map == null || names.length != canonicalCount) {
            Map<String, String> built = new HashMap<String, String>();
            for (String name : names) {
                if (name == null || name.isEmpty()) continue;
                String lowerName = name.toLowerCase(Locale.ROOT);
                if (!built.containsKey(lowerName)) built.put(lowerName, name);
            }
            canonicalNames = built;
            canonicalCount = names.length;
            map = built;
        }
        return map.get(lower);
    }

    @Override
    public boolean matchesOre(String oreName, String item, int meta) {
        if (oreName == null || oreName.isEmpty() || item == null || item.isEmpty()) return false;
        if (meta >= 0) return oreNames(item, meta).contains(oreName);
        List<String> names = anyMetaOreNames().get(item);
        return names != null && names.contains(oreName);
    }

    private static String[] safeOreNames() {
        try {
            String[] names = OreDictionary.getOreNames();
            return names == null ? new String[0] : names;
        } catch (RuntimeException | LinkageError e) {
            ORE_WARN.warn("ore lookup: failed to read ore dictionary names", e);
            return new String[0];
        }
    }

    private Map<String, List<String>> anyMetaOreNames() {
        Map<String, List<String>> cached = anyMetaOreNames;
        if (cached != null) return cached;
        synchronized (this) {
            cached = anyMetaOreNames;
            if (cached != null) return cached;
            Map<String, TreeSet<String>> sets = new HashMap<String, TreeSet<String>>();
            for (String name : safeOreNames()) {
                if (name == null || name.isEmpty()) continue;
                List<ItemStack> stacks = rawOres(name);
                if (stacks == null) continue;
                for (ItemStack stack : stacks) {
                    if (stack == null || stack.getItem() == null) continue;
                    String itemName = rawRegistryName(stack.getItem());
                    if (itemName == null || itemName.isEmpty()) continue;
                    TreeSet<String> names = sets.get(itemName);
                    if (names == null) {
                        names = new TreeSet<String>();
                        sets.put(itemName, names);
                    }
                    names.add(name);
                }
            }
            Map<String, List<String>> built = new HashMap<String, List<String>>(sets.size());
            for (Map.Entry<String, TreeSet<String>> entry : sets.entrySet()) {
                built.put(entry.getKey(), Collections.unmodifiableList(new ArrayList<String>(entry.getValue())));
            }
            anyMetaOreNames = built;
            return built;
        }
    }

    private static List<ItemStack> rawOres(String oreName) {
        try {
            if (!OreDictionary.doesOreNameExist(oreName)) return Collections.emptyList();
            return OreDictionary.getOres(oreName);
        } catch (RuntimeException | LinkageError e) {
            ORE_WARN.warn("ore lookup: failed to read ores for " + oreName, e);
            return Collections.emptyList();
        }
    }

    private static String rawRegistryName(Item item) {
        try {
            String name = Item.itemRegistry.getNameForObject(item);
            return name == null ? "" : name;
        } catch (RuntimeException | LinkageError e) {
            ORE_WARN.warn("ore lookup: failed to read item registry name", e);
            return "";
        }
    }

    private static ItemStack createStack(String item, int meta) {
        try {
            if (Item.itemRegistry == null) return null;
            Object obj = Item.itemRegistry.getObject(item);
            if (!(obj instanceof Item)) return null;
            return new ItemStack((Item) obj, 1, meta);
        } catch (RuntimeException | LinkageError e) {
            ORE_WARN.warn("ore lookup: failed to create item stack for " + item + "@" + meta, e);
            return null;
        }
    }
}
