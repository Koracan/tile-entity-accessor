package com.koracan.bea.ae;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;

/** Full read-only snapshot returned by {@code ae.inspect} for one AE network. */
public final class AeNetworkDetails {

    public final String handle;
    public final boolean powered;
    public final AeEnergyInfo energy;
    public final List<AeNodeInfo> nodes;
    public final AeStorageInfo storage;
    public final List<AeCraftingCpuInfo> craftingCpus;

    public AeNetworkDetails(String handle, boolean powered, AeEnergyInfo energy, List<AeNodeInfo> nodes,
        AeStorageInfo storage, List<AeCraftingCpuInfo> craftingCpus) {
        this.handle = handle == null ? "" : handle;
        this.powered = powered;
        this.energy = energy == null ? AeEnergyInfo.empty() : energy;
        this.nodes = nodes == null ? Collections.<AeNodeInfo>emptyList()
            : Collections.unmodifiableList(new ArrayList<AeNodeInfo>(nodes));
        this.storage = storage == null ? AeStorageInfo.aggregate(null) : storage;
        this.craftingCpus = craftingCpus == null ? Collections.<AeCraftingCpuInfo>emptyList()
            : Collections.unmodifiableList(new ArrayList<AeCraftingCpuInfo>(craftingCpus));
    }

    public JsonObject toJson(boolean includeNbt) {
        JsonObject o = new JsonObject();
        o.addProperty("handle", handle);
        o.addProperty("powered", powered);
        o.add("energy", energy.toJson());
        JsonArray nodeArray = new JsonArray();
        for (AeNodeInfo node : nodes) {
            nodeArray.add(node.toJson());
        }
        o.add("nodes", nodeArray);
        o.add("storage", storage.toJson(includeNbt));
        JsonObject crafting = new JsonObject();
        JsonArray cpuArray = new JsonArray();
        for (AeCraftingCpuInfo cpu : craftingCpus) {
            cpuArray.add(cpu.toJson(includeNbt));
        }
        crafting.add("cpus", cpuArray);
        o.add("crafting", crafting);
        return o;
    }
}
