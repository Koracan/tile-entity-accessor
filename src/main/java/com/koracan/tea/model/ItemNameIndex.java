package com.koracan.tea.model;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

import com.google.gson.JsonObject;

/**
 * Immutable item-name index backed exclusively by an NEI "Item Panel" CSV dump (columns: Item Name, Item ID, Item
 * meta, Has NBT, Display Name). The CSV is the single authoritative source for localized item display names; no
 * other language files are merged in.
 */
public final class ItemNameIndex {

    public static final String MATCH_ITEM = "item";
    public static final String MATCH_EXACT = "exact";
    public static final String MATCH_PREFIX = "prefix";
    public static final String MATCH_CONTAINS = "contains";

    private static final ItemNameIndex EMPTY = new ItemNameIndex(Collections.<Entry>emptyList(), false);
    private static volatile ItemNameIndex current = EMPTY;

    /** One unique row from the item panel CSV. */
    public static final class Entry {

        public final String item;
        public final int meta;
        public final boolean hasNbt;
        public final String displayZh;
        final String normalizedItem;
        final String normalizedDisplay;

        Entry(String item, int meta, boolean hasNbt, String displayZh) {
            this.item = item;
            this.meta = meta;
            this.hasNbt = hasNbt;
            this.displayZh = displayZh;
            this.normalizedItem = normalize(item);
            this.normalizedDisplay = normalize(displayZh);
        }

        public JsonObject toJson() {
            JsonObject o = new JsonObject();
            o.addProperty("item", ItemAliases.abbreviate(item));
            if (meta != 0) o.addProperty("meta", meta);
            o.addProperty("displayZh", displayZh);
            if (hasNbt) o.addProperty("hasNbt", true);
            return o;
        }
    }

    /** One ranked query match. */
    public static final class Match {

        public final Entry entry;
        public final int tier;
        public final String kind;

        Match(Entry entry, int tier, String kind) {
            this.entry = entry;
            this.tier = tier;
            this.kind = kind;
        }
    }

    private final List<Entry> entries;
    private final Map<String, List<Entry>> byItemMeta;
    private final Map<String, List<Entry>> byItemMetaNbt;
    private final boolean loaded;

    private ItemNameIndex(List<Entry> entries, boolean loaded) {
        this.entries = Collections.unmodifiableList(new ArrayList<Entry>(entries));
        this.loaded = loaded;
        Map<String, List<Entry>> all = new HashMap<String, List<Entry>>();
        Map<String, List<Entry>> byNbt = new HashMap<String, List<Entry>>();
        for (Entry entry : this.entries) {
            String key = itemMetaKey(entry.item, entry.meta);
            List<Entry> list = all.get(key);
            if (list == null) {
                list = new ArrayList<Entry>();
                all.put(key, list);
            }
            list.add(entry);
            String nbtKey = itemMetaNbtKey(entry.item, entry.meta, entry.hasNbt);
            List<Entry> nbtList = byNbt.get(nbtKey);
            if (nbtList == null) {
                nbtList = new ArrayList<Entry>();
                byNbt.put(nbtKey, nbtList);
            }
            nbtList.add(entry);
        }
        this.byItemMeta = all;
        this.byItemMetaNbt = byNbt;
    }

    public static ItemNameIndex empty() {
        return EMPTY;
    }

    public static ItemNameIndex current() {
        return current;
    }

    public static void install(ItemNameIndex index) {
        current = index == null ? EMPTY : index;
    }

    /** Loads an item panel CSV file. Missing or malformed files raise IOException. */
    public static ItemNameIndex load(File file) throws IOException {
        if (file == null) throw new IOException("item panel CSV path is null");
        if (!file.isFile()) throw new IOException("item panel CSV not found: " + file.getPath());
        byte[] bytes = Files.readAllBytes(file.toPath());
        String text = new String(bytes, StandardCharsets.UTF_8);
        if (text.startsWith("\uFEFF")) text = text.substring(1);
        return parse(text);
    }

    /** Parses CSV text in NEI ItemPanelDumper format. */
    public static ItemNameIndex parse(String csv) throws IOException {
        if (csv == null) throw new IOException("item panel CSV is null");
        String text = csv;
        if (text.startsWith("\uFEFF")) text = text.substring(1);
        List<List<String>> records = parseCsv(text);
        if (records.isEmpty()) throw new IOException("item panel CSV is empty");
        List<String> header = records.get(0);
        Map<String, Integer> columns = new HashMap<String, Integer>();
        for (int i = 0; i < header.size(); i++) {
            columns.put(
                header.get(i)
                    .trim()
                    .toLowerCase(Locale.ROOT),
                Integer.valueOf(i));
        }
        Integer itemCol = requireColumn(columns, "item name");
        Integer metaCol = requireColumn(columns, "item meta");
        Integer nbtCol = requireColumn(columns, "has nbt");
        Integer displayCol = requireColumn(columns, "display name");
        int maxCol = Math.max(Math.max(itemCol, metaCol), Math.max(nbtCol, displayCol));
        Set<String> seen = new LinkedHashSet<String>();
        List<Entry> entries = new ArrayList<Entry>();
        for (int rowIndex = 1; rowIndex < records.size(); rowIndex++) {
            List<String> row = records.get(rowIndex);
            if (isBlankRow(row)) continue;
            if (row.size() <= maxCol) {
                throw new IOException("item panel CSV row " + (rowIndex + 1) + " has too few columns");
            }
            String item = row.get(itemCol)
                .trim();
            String display = row.get(displayCol)
                .trim();
            if (item.isEmpty() || display.isEmpty()) continue;
            int meta;
            try {
                meta = Integer.parseInt(
                    row.get(metaCol)
                        .trim());
            } catch (NumberFormatException e) {
                throw new IOException("item panel CSV row " + (rowIndex + 1) + " has invalid item meta", e);
            }
            if (meta < 0) {
                throw new IOException("item panel CSV row " + (rowIndex + 1) + " has negative item meta");
            }
            boolean hasNbt = "true".equalsIgnoreCase(
                row.get(nbtCol)
                    .trim());
            String dedupeKey = item + "\u0000" + meta + "\u0000" + hasNbt + "\u0000" + display;
            if (!seen.add(dedupeKey)) continue;
            entries.add(new Entry(item, meta, hasNbt, display));
        }
        return new ItemNameIndex(entries, true);
    }

    public boolean isEmpty() {
        return entries.isEmpty();
    }

    public boolean isLoaded() {
        return loaded;
    }

    public int size() {
        return entries.size();
    }

    public List<Entry> entries() {
        return entries;
    }

    /**
     * Returns the single unambiguous Chinese display name for an item stack identity, or an empty string when the CSV
     * has no entry or several different names for that identity.
     */
    public String displayZhFor(String item, int meta, boolean hasNbt) {
        List<Entry> list = byItemMetaNbt.get(itemMetaNbtKey(item, meta, hasNbt));
        if (list == null || list.isEmpty()) list = byItemMeta.get(itemMetaKey(item, meta));
        if (list == null || list.isEmpty()) return "";
        String only = null;
        for (Entry entry : list) {
            if (only == null) {
                only = entry.displayZh;
            } else if (!only.equals(entry.displayZh)) {
                return "";
            }
        }
        return only == null ? "" : only;
    }

    /** True when query equals or is contained in any Chinese display name for the item/meta. */
    public boolean matchesDisplay(String item, int meta, String query) {
        String q = normalize(query);
        if (q.isEmpty()) return false;
        List<Entry> list = byItemMeta.get(itemMetaKey(item, meta));
        if (list == null) return false;
        for (Entry entry : list) {
            if (!entry.normalizedDisplay.isEmpty() && entry.normalizedDisplay.contains(q)) return true;
        }
        return false;
    }

    /** True when query equals a Chinese display name for the item/meta. */
    public boolean matchesExactDisplay(String item, int meta, String query) {
        String q = normalize(query);
        if (q.isEmpty()) return false;
        List<Entry> list = byItemMeta.get(itemMetaKey(item, meta));
        if (list == null) return false;
        for (Entry entry : list) {
            if (!entry.normalizedDisplay.isEmpty() && entry.normalizedDisplay.equals(q)) return true;
        }
        return false;
    }

    /** All matching rows sorted by match tier (exact registry/meta, exact name, prefix name, substring name). */
    public List<Match> search(String query) {
        String q = normalize(ItemAliases.expandQuery(query));
        if (q.isEmpty()) return Collections.emptyList();
        List<Match> matches = new ArrayList<Match>();
        for (Entry entry : entries) {
            Match match = match(entry, q);
            if (match != null) matches.add(match);
        }
        Collections.sort(matches, new Comparator<Match>() {

            @Override
            public int compare(Match a, Match b) {
                return Integer.compare(a.tier, b.tier);
            }
        });
        return matches;
    }

    /**
     * Best-tier matches for resolving a single item spec. When metaFilter is non-null only rows with that meta are
     * considered. Results keep CSV order within the same tier.
     */
    public List<Match> bestMatches(String query, Integer metaFilter) {
        List<Match> matches = search(query);
        List<Match> filtered = new ArrayList<Match>();
        for (Match match : matches) {
            if (metaFilter != null && match.entry.meta != metaFilter.intValue()) continue;
            filtered.add(match);
        }
        if (filtered.isEmpty()) return filtered;
        int bestTier = filtered.get(0).tier;
        List<Match> best = new ArrayList<Match>();
        for (Match match : filtered) {
            if (match.tier != bestTier) break;
            best.add(match);
        }
        return best;
    }

    private static Match match(Entry entry, String q) {
        if (entry.normalizedItem.equals(q)) return new Match(entry, 0, MATCH_ITEM);
        String itemMeta = normalize(entry.item + "@" + entry.meta);
        if (itemMeta.equals(q)) return new Match(entry, 0, MATCH_ITEM);
        if (entry.normalizedDisplay.equals(q)) return new Match(entry, 1, MATCH_EXACT);
        if (!entry.normalizedDisplay.isEmpty() && entry.normalizedDisplay.startsWith(q)) {
            return new Match(entry, 2, MATCH_PREFIX);
        }
        if (!entry.normalizedDisplay.isEmpty() && entry.normalizedDisplay.contains(q)) {
            return new Match(entry, 3, MATCH_CONTAINS);
        }
        return null;
    }

    static String normalize(String text) {
        if (text == null) return "";
        String n = Normalizer.normalize(text, Normalizer.Form.NFKC);
        StringBuilder sb = new StringBuilder(n.length());
        for (int i = 0; i < n.length(); i++) {
            char c = n.charAt(i);
            if (c == '\u00a7') {
                i++;
                continue;
            }
            if (Character.isWhitespace(c)) continue;
            sb.append(c);
        }
        return sb.toString()
            .toLowerCase(Locale.ROOT);
    }

    private static String itemMetaKey(String item, int meta) {
        return (item == null ? "" : item) + "\u0000" + meta;
    }

    private static String itemMetaNbtKey(String item, int meta, boolean hasNbt) {
        return itemMetaKey(item, meta) + "\u0000" + hasNbt;
    }

    private static Integer requireColumn(Map<String, Integer> columns, String name) throws IOException {
        Integer index = columns.get(name);
        if (index == null) throw new IOException("item panel CSV is missing required column: " + name);
        return index;
    }

    private static boolean isBlankRow(List<String> row) {
        for (String field : row) {
            if (field != null && !field.trim()
                .isEmpty()) return false;
        }
        return true;
    }

    private static List<List<String>> parseCsv(String text) {
        List<List<String>> records = new ArrayList<List<String>>();
        List<String> record = new ArrayList<String>();
        StringBuilder field = new StringBuilder();
        boolean inQuotes = false;
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (inQuotes) {
                if (c == '"') {
                    if (i + 1 < text.length() && text.charAt(i + 1) == '"') {
                        field.append('"');
                        i++;
                    } else {
                        inQuotes = false;
                    }
                } else {
                    field.append(c);
                }
                continue;
            }
            if (c == '"' && field.length() == 0) {
                inQuotes = true;
            } else if (c == ',') {
                record.add(field.toString());
                field.setLength(0);
            } else if (c == '\r' || c == '\n') {
                if (c == '\r' && i + 1 < text.length() && text.charAt(i + 1) == '\n') i++;
                record.add(field.toString());
                field.setLength(0);
                records.add(record);
                record = new ArrayList<String>();
            } else {
                field.append(c);
            }
        }
        if (field.length() > 0 || !record.isEmpty()) {
            record.add(field.toString());
            records.add(record);
        }
        return records;
    }
}
