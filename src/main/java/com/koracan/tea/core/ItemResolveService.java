package com.koracan.tea.core;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

import com.koracan.tea.model.ErrorCodes;
import com.koracan.tea.model.ItemId;
import com.koracan.tea.model.ItemLookup;
import com.koracan.tea.model.ItemNameIndex;
import com.koracan.tea.model.ItemQueryText;
import com.koracan.tea.model.ItemStackData;
import com.koracan.tea.rpc.RpcException;

public final class ItemResolveService {

    public static final int DEFAULT_LIMIT = 50;
    public static final int MAX_LIMIT = 200;
    public static final String MATCH_ORE = "ore";

    private final ItemLookup lookup;

    public ItemResolveService(ItemLookup lookup) {
        this.lookup = lookup == null ? ItemLookup.empty() : lookup;
    }

    public ResolveResult resolve(ResolveRequest request) {
        if (!lookup.indexLoaded()) {
            throw new RpcException(
                ErrorCodes.UNSUPPORTED,
                "Item name index is not loaded; place the NEI itempanel.csv in the server config directory");
        }
        List<ItemNameIndex.Match> matches = lookup.search(request.query);
        ItemCandidate registryFallback = null;
        if (!hasExactItemMatch(matches)) registryFallback = registryCandidate(request.query);

        List<ItemCandidate> all = new ArrayList<ItemCandidate>();
        Set<String> identities = new LinkedHashSet<String>();
        if (registryFallback != null) {
            all.add(registryFallback);
            identities.add(identityKey(registryFallback));
        }
        for (ItemNameIndex.Match match : matches) {
            ItemCandidate candidate = new ItemCandidate(
                match.entry.item,
                match.entry.meta,
                null,
                match.entry.displayZh,
                match.entry.hasNbt,
                lookup.oreNames(match.entry.item, match.entry.meta),
                match.kind);
            all.add(candidate);
            identities.add(identityKey(candidate));
        }

        String canonicalOre = lookup.canonicalOreName(request.query);
        if (canonicalOre != null) {
            List<ItemStackData> members = new ArrayList<ItemStackData>(lookup.ores(canonicalOre));
            Collections.sort(members, new Comparator<ItemStackData>() {

                @Override
                public int compare(ItemStackData a, ItemStackData b) {
                    if (a == null) return b == null ? 0 : 1;
                    if (b == null) return -1;
                    String ia = a.item == null ? "" : a.item.registryName();
                    String ib = b.item == null ? "" : b.item.registryName();
                    int c = ia.compareTo(ib);
                    if (c != 0) return c;
                    return Integer.compare(a.meta, b.meta);
                }
            });
            for (ItemStackData member : members) {
                if (member == null || member.item == null || member.item.isEmpty()) continue;
                ItemCandidate candidate = oreCandidate(member);
                if (!identities.add(identityKey(candidate))) continue;
                all.add(candidate);
            }
        }

        int total = all.size();
        int start = Math.min(request.offset, total);
        int end = (int) Math.min((long) total, (long) start + request.limit);
        List<ItemCandidate> page = new ArrayList<ItemCandidate>(all.subList(start, end));
        return new ResolveResult(request.query, page, total, end < total ? Integer.valueOf(end) : null);
    }

    private static boolean hasExactItemMatch(List<ItemNameIndex.Match> matches) {
        for (ItemNameIndex.Match match : matches) {
            if (ItemNameIndex.MATCH_ITEM.equals(match.kind)) return true;
        }
        return false;
    }

    private ItemCandidate registryCandidate(ItemQueryText query) {
        String expanded = query.expanded();
        String itemQuery = expanded;
        int meta = 0;
        int at = expanded.lastIndexOf('@');
        if (at >= 0) {
            itemQuery = expanded.substring(0, at);
            String metaText = expanded.substring(at + 1);
            if (itemQuery.isEmpty() || metaText.isEmpty()) return null;
            for (int i = 0; i < metaText.length(); i++) {
                char ch = metaText.charAt(i);
                if (ch < '0' || ch > '9') return null;
            }
            try {
                meta = Integer.parseInt(metaText);
            } catch (NumberFormatException ex) {
                return null;
            }
        }
        ItemId canonical = lookup.canonicalItemId(ItemQueryText.of(itemQuery));
        if (canonical == null) return null;
        String display = lookup.displayName(canonical, meta);
        return new ItemCandidate(
            canonical,
            meta,
            display,
            null,
            false,
            lookup.oreNames(canonical, meta),
            ItemNameIndex.MATCH_ITEM);
    }

    private ItemCandidate oreCandidate(ItemStackData member) {
        String display = null;
        String displayZh = null;
        if (member.meta >= 0) {
            String zh = lookup.displayZh(member.item, member.meta, false);
            if (!zh.isEmpty()) {
                displayZh = zh;
            } else {
                display = member.display;
                if (display == null || display.isEmpty()) {
                    display = lookup.displayName(member.item, member.meta);
                }
            }
        } else if (member.display != null && !member.display.isEmpty()) {
            display = member.display;
        }
        return new ItemCandidate(
            member.item,
            member.meta,
            display,
            displayZh,
            false,
            lookup.oreNames(member.item, member.meta),
            MATCH_ORE);
    }

    private static String identityKey(ItemCandidate candidate) {
        return candidate.item.registryName() + "|" + candidate.meta;
    }
}
