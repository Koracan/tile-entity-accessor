package com.koracan.tea.ae;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;
import com.koracan.tea.mc.NbtJson;
import com.koracan.tea.model.CompactStacks;
import com.koracan.tea.model.FluidStackData;
import com.koracan.tea.model.ItemLookup;
import com.koracan.tea.model.ItemStackData;
import com.koracan.tea.model.Pos;

public final class AeViews {

    private AeViews() {}

    public static JsonObject pos(Pos pos) {
        Pos p = pos == null ? new Pos(0, 0, 0, 0) : pos;
        JsonObject o = new JsonObject();
        o.addProperty("dim", p.dim);
        o.addProperty("x", p.x);
        o.addProperty("y", p.y);
        o.addProperty("z", p.z);
        return o;
    }

    /** Compact coordinate array: {@code [x,y,z]} when {@code sharedDim} is present, else {@code [dim,x,y,z]}. */
    public static JsonArray compactPos(Pos pos, Integer sharedDim) {
        Pos p = pos == null ? new Pos(0, 0, 0, 0) : pos;
        JsonArray out = new JsonArray();
        if (sharedDim == null) out.add(new JsonPrimitive(p.dim));
        out.add(new JsonPrimitive(p.x));
        out.add(new JsonPrimitive(p.y));
        out.add(new JsonPrimitive(p.z));
        return out;
    }

    /** Returns the sole dimension shared by all positions, or {@code null} when empty or mixed-dimension. */
    public static Integer sharedDim(List<Pos> positions) {
        if (positions == null || positions.isEmpty()) return null;
        Integer dim = null;
        for (Pos pos : positions) {
            if (pos == null) continue;
            if (dim == null) {
                dim = Integer.valueOf(pos.dim);
            } else if (dim.intValue() != pos.dim) {
                return null;
            }
        }
        return dim;
    }

    /** Side name, with the empty string for nodes without a face. */
    public static String sideText(int side) {
        String name = AeTopologyNode.sideName(side);
        return name == null ? "" : name;
    }

    /** Type palette in first-appearance order: {@code typeIndex} points into {@code [[type,name], ...]}. */
    public static final class TypePalette {

        private final Map<String, Integer> indexes = new LinkedHashMap<String, Integer>();
        private final List<String> types = new ArrayList<String>();
        private final List<String> names = new ArrayList<String>();

        public int indexOf(String type, String name) {
            String t = type == null ? "" : type;
            String n = name == null ? "" : name;
            String key = t + "\u0000" + n;
            Integer existing = indexes.get(key);
            if (existing != null) return existing.intValue();
            int next = types.size();
            indexes.put(key, Integer.valueOf(next));
            types.add(t);
            names.add(n);
            return next;
        }

        public JsonArray toJson() {
            JsonArray out = new JsonArray();
            for (int i = 0; i < types.size(); i++) {
                JsonArray entry = new JsonArray();
                entry.add(new JsonPrimitive(types.get(i)));
                entry.add(new JsonPrimitive(names.get(i)));
                out.add(entry);
            }
            return out;
        }
    }

    public static JsonObject energy(AeEnergyInfo energy) {
        JsonObject o = new JsonObject();
        o.addProperty("stored", energy.stored);
        o.addProperty("maxStored", energy.maxStored);
        o.addProperty("avgUsage", energy.avgUsage);
        o.addProperty("avgInjection", energy.avgInjection);
        return o;
    }

    public static JsonObject networkSummary(AeNetworkSummary network) {
        JsonObject o = new JsonObject();
        o.addProperty("handle", network.handle);
        o.addProperty("powered", network.powered);
        o.addProperty("nodeCount", network.nodeCount);
        o.addProperty("itemTypes", network.itemTypes);
        o.addProperty("fluidTypes", network.fluidTypes);
        o.addProperty("craftingCpus", network.craftingCpus);
        o.addProperty("busyCpus", network.busyCpus);
        return o;
    }

    public static JsonObject networks(List<AeNetworkSummary> networks) {
        JsonObject o = new JsonObject();
        JsonArray array = new JsonArray();
        if (networks != null) {
            for (AeNetworkSummary network : networks) {
                if (network != null) array.add(networkSummary(network));
            }
        }
        o.add("networks", array);
        return o;
    }

    public static JsonObject networkGet(AeNetworkPage result) {
        AeNetworkView view = result.view;
        AeTopologyQuery.Page page = result.page;
        JsonObject out = new JsonObject();

        List<AeTopologyQuery.NodePage> nodePages = new ArrayList<AeTopologyQuery.NodePage>();
        for (AeTopologyQuery.NodePage nodePage : page.nodes) {
            if (nodePage != null && nodePage.node != null) nodePages.add(nodePage);
        }
        Map<String, Integer> nodeIndexes = new LinkedHashMap<String, Integer>();
        for (int i = 0; i < nodePages.size(); i++) {
            String handle = nodePages.get(i).node.handle;
            if (handle != null && !nodeIndexes.containsKey(handle)) {
                nodeIndexes.put(handle, Integer.valueOf(i));
            }
        }

        List<Pos> positions = new ArrayList<Pos>();
        for (AeTopologyQuery.NodePage nodePage : nodePages) {
            positions.add(nodePage.node.pos);
            for (AeTopologyQuery.LinkView linkView : nodePage.links) {
                if (linkView == null || linkView.link == null) continue;
                if (!nodeIndexes.containsKey(linkView.link.to)) positions.add(linkView.link.pos);
            }
        }
        Integer sharedDim = sharedDim(positions);

        JsonObject network = new JsonObject();
        network.addProperty("h", view.handle);
        network.addProperty("p", view.powered);
        AeEnergyInfo energy = view.energy == null ? AeEnergyInfo.empty() : view.energy;
        JsonArray energyArray = new JsonArray();
        energyArray.add(new JsonPrimitive(energy.stored));
        energyArray.add(new JsonPrimitive(energy.maxStored));
        energyArray.add(new JsonPrimitive(energy.avgUsage));
        energyArray.add(new JsonPrimitive(energy.avgInjection));
        network.add("e", energyArray);
        JsonArray counts = new JsonArray();
        counts.add(new JsonPrimitive(page.total));
        counts.add(new JsonPrimitive(page.inScope));
        counts.add(new JsonPrimitive(page.matched));
        network.add("c", counts);
        out.add("network", network);
        if (sharedDim != null) out.addProperty("dim", sharedDim.intValue());

        TypePalette palette = new TypePalette();
        for (AeTopologyQuery.NodePage nodePage : nodePages) {
            palette.indexOf(nodePage.node.type, nodePage.node.name);
        }
        out.add("types", palette.toJson());

        JsonArray nodes = new JsonArray();
        for (AeTopologyQuery.NodePage nodePage : nodePages) {
            AeTopologyNode node = nodePage.node;
            JsonArray tuple = new JsonArray();
            tuple.add(new JsonPrimitive(node.handle == null ? "" : node.handle));
            tuple.add(compactPos(node.pos, sharedDim));
            tuple.add(new JsonPrimitive(palette.indexOf(node.type, node.name)));
            tuple.add(new JsonPrimitive(sideText(node.side)));
            tuple.add(new JsonPrimitive(joinFlags(node.flags)));
            tuple.add(new JsonPrimitive(statusText(node.active, node.meetsChannel)));
            JsonArray links = new JsonArray();
            for (AeTopologyQuery.LinkView linkView : nodePage.links) {
                if (linkView == null || linkView.link == null) continue;
                AeTopologyLink link = linkView.link;
                JsonArray linkTuple = new JsonArray();
                Integer targetIndex = nodeIndexes.get(link.to);
                if (targetIndex != null) {
                    linkTuple.add(new JsonPrimitive(targetIndex.intValue()));
                } else {
                    JsonArray stub = new JsonArray();
                    stub.add(new JsonPrimitive(link.to == null ? "" : link.to));
                    stub.add(compactPos(link.pos, sharedDim));
                    linkTuple.add(stub);
                }
                linkTuple.add(new JsonPrimitive(sideText(link.side)));
                linkTuple.add(new JsonPrimitive(linkView.inScope));
                if (link.channels != null) linkTuple.add(new JsonPrimitive(link.channels.intValue()));
                links.add(linkTuple);
            }
            tuple.add(links);
            nodes.add(tuple);
        }
        out.add("nodes", nodes);
        out.addProperty("truncated", page.truncated);
        String nextCursor = page.nextCursor();
        if (nextCursor != null) out.addProperty("nextCursor", nextCursor);
        return out;
    }

    public static JsonObject networkResolve(AeResolveResult result) {
        JsonObject out = new JsonObject();
        out.addProperty("handle", result.handle == null ? "" : result.handle);
        List<AeResolvedNode> nodes = new ArrayList<AeResolvedNode>();
        for (AeResolvedNode node : result.nodes) {
            if (node != null) nodes.add(node);
        }
        List<Pos> positions = new ArrayList<Pos>();
        for (AeResolvedNode node : nodes) {
            positions.add(node.pos);
        }
        Integer sharedDim = sharedDim(positions);
        if (sharedDim != null) out.addProperty("dim", sharedDim.intValue());
        TypePalette palette = new TypePalette();
        for (AeResolvedNode node : nodes) {
            palette.indexOf(node.type, node.name);
        }
        out.add("types", palette.toJson());
        JsonArray array = new JsonArray();
        for (AeResolvedNode node : nodes) {
            JsonArray tuple = new JsonArray();
            tuple.add(new JsonPrimitive(node.handle == null ? "" : node.handle));
            tuple.add(compactPos(node.pos, sharedDim));
            tuple.add(new JsonPrimitive(palette.indexOf(node.type, node.name)));
            tuple.add(new JsonPrimitive(sideText(node.side)));
            array.add(tuple);
        }
        out.add("nodes", array);
        return out;
    }

    public static JsonObject storageList(StorageListResponse result, ItemLookup lookup) {
        JsonObject out = new JsonObject();
        JsonArray items = new JsonArray();
        JsonArray fluids = new JsonArray();
        JsonObject nbt = null;
        if (result.resources != null) {
            for (AeStoredResource entry : result.resources) {
                if (entry == null) continue;
                if (entry.isItem()) {
                    ItemStackData data = itemWithDigest(entry.item);
                    if (data == null) continue;
                    String token = CompactStacks
                        .appendCraftable(CompactStacks.itemToken(data, entry.count), entry.craftable);
                    token = CompactStacks.appendInlineName(token, CompactStacks.itemDisplayName(data, lookup));
                    items.add(new JsonPrimitive(token));
                    if (result.includeNbt && data.nbt != null) {
                        String key = CompactStacks.itemKeyWithDigest(data);
                        if (!key.isEmpty()) {
                            if (nbt == null) nbt = new JsonObject();
                            if (!nbt.has(key)) nbt.add(key, data.nbt);
                        }
                    }
                } else if (entry.isFluid()) {
                    FluidStackData data = entry.fluid;
                    if (data == null) continue;
                    String token = CompactStacks
                        .appendCraftable(CompactStacks.fluidToken(data, entry.count), entry.craftable);
                    token = CompactStacks.appendInlineName(token, CompactStacks.fluidDisplayName(data));
                    fluids.add(new JsonPrimitive(token));
                }
            }
        }
        out.add("items", items);
        out.add("fluids", fluids);
        out.addProperty("matched", result.matched);
        JsonArray totalTypes = new JsonArray();
        totalTypes.add(new JsonPrimitive(result.itemTypes));
        totalTypes.add(new JsonPrimitive(result.fluidTypes));
        out.add("totalTypes", totalTypes);
        if (result.nextOffset != null) out.addProperty("nextCursor", String.valueOf(result.nextOffset));
        if (nbt != null) out.add("nbt", nbt);
        return out;
    }

    private static ItemStackData itemWithDigest(ItemStackData data) {
        if (data == null) return null;
        String digest = data.nbtDigest;
        if ((digest == null || digest.isEmpty()) && data.nbt != null) {
            String computed = NbtJson.digest(data.nbt);
            if (computed != null && !computed.isEmpty()) {
                return new ItemStackData(
                    data.item,
                    data.meta,
                    data.count,
                    data.display,
                    data.nbt,
                    computed,
                    data.hasNbt);
            }
        }
        return data;
    }

    private static String joinFlags(List<String> flags) {
        StringBuilder sb = new StringBuilder();
        if (flags != null) {
            for (String flag : flags) {
                if (flag == null || flag.isEmpty()) continue;
                if (sb.length() > 0) sb.append(',');
                sb.append(flag);
            }
        }
        return sb.toString();
    }

    private static String statusText(boolean active, boolean meetsChannel) {
        if (active && meetsChannel) return "";
        StringBuilder sb = new StringBuilder();
        if (!active) sb.append('x');
        if (!meetsChannel) sb.append('m');
        return sb.toString();
    }

    public static JsonObject storageGet(StorageGetResponse result) {
        JsonObject out = new JsonObject();
        out.addProperty("stored", result.stored);
        out.addProperty("craftable", result.craftable);
        return out;
    }
}
