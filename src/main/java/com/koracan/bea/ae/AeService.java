package com.koracan.bea.ae;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Supplier;

import net.minecraft.item.ItemStack;
import net.minecraft.server.MinecraftServer;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.world.WorldServer;
import net.minecraftforge.common.util.ForgeDirection;

import com.google.common.collect.ImmutableSet;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.koracan.bea.BeaMod;
import com.koracan.bea.model.BeaException;
import com.koracan.bea.model.ErrorCodes;
import com.koracan.bea.model.ItemStackData;
import com.koracan.bea.model.Pos;
import com.koracan.bea.rpc.ApiModule;
import com.koracan.bea.rpc.ApiRegistry;
import com.koracan.bea.rpc.RpcContext;
import com.koracan.bea.rpc.RpcException;
import com.koracan.bea.rpc.RpcMethod;

import appeng.api.networking.GridFlags;
import appeng.api.networking.IGrid;
import appeng.api.networking.IGridBlock;
import appeng.api.networking.IGridCache;
import appeng.api.networking.IGridHost;
import appeng.api.networking.IGridNode;
import appeng.api.networking.crafting.ICraftingCPU;
import appeng.api.networking.crafting.ICraftingGrid;
import appeng.api.networking.energy.IEnergyGrid;
import appeng.api.networking.storage.IStorageGrid;
import appeng.api.parts.IPart;
import appeng.api.parts.IPartHost;
import appeng.api.storage.IMEMonitor;
import appeng.api.storage.data.IAEItemStack;
import appeng.api.storage.data.IItemList;
import appeng.api.util.DimensionalCoord;
import appeng.api.util.IReadOnlyCollection;

/**
 * Read-only Applied Energistics 2 network view exposing {@code ae.list} and {@code ae.inspect}. All discovery and grid
 * reads happen on the server tick thread; every call rescans loaded tile entities so stale/unloaded grids are never
 * returned and handles always resolve by grid UUID.
 */
public final class AeService implements ApiModule {

    private final Supplier<MinecraftServer> serverSupplier;

    public AeService() {
        this(new Supplier<MinecraftServer>() {

            @Override
            public MinecraftServer get() {
                return MinecraftServer.getServer();
            }
        });
    }

    public AeService(Supplier<MinecraftServer> serverSupplier) {
        if (serverSupplier == null) throw new IllegalArgumentException("serverSupplier must not be null");
        this.serverSupplier = serverSupplier;
    }

    @Override
    public void register(ApiRegistry registry) {
        registry.register("ae.list", new RpcMethod() {

            @Override
            public Object invoke(JsonObject params, RpcContext ctx) {
                return listNetworks();
            }
        });
        registry.register("ae.inspect", new RpcMethod() {

            @Override
            public Object invoke(JsonObject params, RpcContext ctx) {
                return inspectNetwork(params);
            }
        });
    }

    /** Builds the {@code ae.list} response. */
    public JsonObject listNetworks() {
        Map<UUID, IGrid> grids = discoverGrids();
        List<AeNetworkSummary> summaries = new ArrayList<AeNetworkSummary>();
        for (Map.Entry<UUID, IGrid> entry : grids.entrySet()) {
            try {
                summaries.add(summarize(entry.getKey(), entry.getValue()));
            } catch (RuntimeException e) {
                BeaMod.LOG.warn("ae.list: failed to summarize AE grid " + entry.getKey(), e);
            }
        }
        Collections.sort(summaries, new Comparator<AeNetworkSummary>() {

            @Override
            public int compare(AeNetworkSummary a, AeNetworkSummary b) {
                return a.handle.compareTo(b.handle);
            }
        });
        return AeJson.listResponse(summaries);
    }

    private JsonObject inspectNetwork(JsonObject params) {
        if (params == null) {
            throw new RpcException(-32602, "ae.inspect requires parameters with 'handle'");
        }
        JsonElement handleEl = params.get("handle");
        if (handleEl == null || !handleEl.isJsonPrimitive()
            || !handleEl.getAsJsonPrimitive()
                .isString()) {
            throw new RpcException(-32602, "ae.inspect requires string parameter 'handle'");
        }
        String handle = handleEl.getAsString();
        if (handle.isEmpty()) {
            throw new RpcException(-32602, "ae.inspect parameter 'handle' must not be empty");
        }
        boolean includeNbt = false;
        JsonElement nbtEl = params.get("nbt");
        if (nbtEl != null) {
            if (!nbtEl.isJsonPrimitive() || !nbtEl.getAsJsonPrimitive()
                .isBoolean()) {
                throw new RpcException(-32602, "ae.inspect parameter 'nbt' must be a boolean");
            }
            includeNbt = nbtEl.getAsBoolean();
        }

        Map<UUID, IGrid> grids = discoverGrids();
        UUID foundId = null;
        IGrid found = null;
        for (Map.Entry<UUID, IGrid> entry : grids.entrySet()) {
            if (handle.equals(AeHandle.fromUuid(entry.getKey()))) {
                foundId = entry.getKey();
                found = entry.getValue();
                break;
            }
        }
        if (found == null) {
            throw new BeaException(ErrorCodes.UNKNOWN_HANDLE, "Unknown AE network handle: " + handle);
        }
        AeNetworkDetails details = buildDetails(AeHandle.fromUuid(foundId), found);
        return AeJson.inspectResponse(details, includeNbt);
    }

    /** Scans loaded worlds and collects every AE grid reachable from loaded grid hosts / parts. */
    Map<UUID, IGrid> discoverGrids() {
        Map<UUID, IGrid> grids = new LinkedHashMap<UUID, IGrid>();
        MinecraftServer server = serverSupplier.get();
        if (server == null) return grids;
        WorldServer[] worlds = server.worldServers;
        if (worlds == null) return grids;
        for (WorldServer world : worlds) {
            if (world == null) continue;
            java.util.Set<TileEntity> tiles = new java.util.LinkedHashSet<TileEntity>();
            try {
                if (world.loadedTileEntityList != null) tiles.addAll(world.loadedTileEntityList);
            } catch (RuntimeException e) {
                // ignore
            }
            // AE tiles override canUpdate() to false unless they have a tick handler, so they are often absent from
            // loadedTileEntityList. Scan the tile entity maps of all loaded chunks instead.
            try {
                net.minecraft.world.chunk.IChunkProvider cp = world.getChunkProvider();
                if (cp instanceof net.minecraft.world.gen.ChunkProviderServer) {
                    List<net.minecraft.world.chunk.Chunk> chunks = ((net.minecraft.world.gen.ChunkProviderServer) cp).loadedChunks;
                    if (chunks != null) {
                        for (net.minecraft.world.chunk.Chunk chunk : chunks) {
                            if (chunk == null || chunk.chunkTileEntityMap == null) continue;
                            for (TileEntity te : chunk.chunkTileEntityMap.values()) {
                                if (te != null) tiles.add(te);
                            }
                        }
                    }
                }
            } catch (RuntimeException e) {
                // best effort
            }
            for (TileEntity obj : tiles) {
                try {
                    collectTile(obj, grids);
                } catch (RuntimeException e) {
                    BeaMod.LOG.warn("ae discovery: failed to inspect tile entity " + obj, e);
                }
            }
        }
        return grids;
    }

    private static void collectTile(TileEntity te, Map<UUID, IGrid> grids) {
        Set<IGridNode> nodes = new LinkedHashSet<IGridNode>();
        if (te instanceof IGridHost) {
            collectHostNodes((IGridHost) te, nodes);
        }
        if (te instanceof IPartHost) {
            IPartHost host = (IPartHost) te;
            for (ForgeDirection dir : ForgeDirection.values()) {
                IPart part;
                try {
                    part = host.getPart(dir);
                } catch (RuntimeException e) {
                    continue;
                }
                if (part == null) continue;
                if (part instanceof IGridHost) {
                    collectHostNodes((IGridHost) part, nodes);
                } else {
                    try {
                        addNode(part.getGridNode(), nodes);
                    } catch (RuntimeException e) {
                        // ignore a misbehaving part
                    }
                }
            }
        }
        for (IGridNode node : nodes) {
            IGrid grid = null;
            try {
                grid = node.getGrid();
            } catch (RuntimeException e) {
                // ignore nodes whose grid is not available
            }
            if (grid == null) continue;
            UUID id;
            try {
                id = grid.getId();
            } catch (RuntimeException e) {
                continue;
            }
            if (id != null && !grids.containsKey(id)) {
                grids.put(id, grid);
            }
        }
    }

    private static void collectHostNodes(IGridHost host, Set<IGridNode> nodes) {
        addNode(safeGetNode(host, ForgeDirection.UNKNOWN), nodes);
        for (ForgeDirection dir : ForgeDirection.VALID_DIRECTIONS) {
            addNode(safeGetNode(host, dir), nodes);
        }
    }

    private static IGridNode safeGetNode(IGridHost host, ForgeDirection side) {
        try {
            return host.getGridNode(side);
        } catch (RuntimeException e) {
            return null;
        }
    }

    private static void addNode(IGridNode node, Set<IGridNode> nodes) {
        if (node != null) nodes.add(node);
    }

    private static <C extends IGridCache> C getCache(IGrid grid, Class<C> cacheClass) {
        try {
            return grid.getCache(cacheClass);
        } catch (RuntimeException e) {
            return null;
        }
    }

    private static AeNetworkSummary summarize(UUID id, IGrid grid) {
        String handle = AeHandle.fromUuid(id);
        int nodeCount = 0;
        IReadOnlyCollection<IGridNode> nodes = grid.getNodes();
        if (nodes != null) nodeCount = nodes.size();

        IEnergyGrid energy = getCache(grid, IEnergyGrid.class);
        boolean powered = false;
        if (energy != null) {
            try {
                powered = energy.isNetworkPowered();
            } catch (RuntimeException e) {
                powered = false;
            }
        }

        int storageTypes = 0;
        IStorageGrid storage = getCache(grid, IStorageGrid.class);
        if (storage != null) {
            try {
                IMEMonitor<IAEItemStack> monitor = storage.getItemInventory();
                if (monitor != null) {
                    IItemList<IAEItemStack> list = monitor.getStorageList();
                    if (list != null) storageTypes = list.size();
                }
            } catch (RuntimeException e) {
                BeaMod.LOG.warn("ae.list: failed to read storage of " + handle, e);
            }
        }

        int craftingCpus = 0;
        int busyCpus = 0;
        ICraftingGrid crafting = getCache(grid, ICraftingGrid.class);
        if (crafting != null) {
            try {
                ImmutableSet<ICraftingCPU> cpus = crafting.getCpus();
                if (cpus != null) {
                    for (ICraftingCPU cpu : cpus) {
                        craftingCpus++;
                        try {
                            if (cpu.isBusy()) busyCpus++;
                        } catch (RuntimeException e) {
                            // ignore a CPU that cannot report its state
                        }
                    }
                }
            } catch (RuntimeException e) {
                BeaMod.LOG.warn("ae.list: failed to read crafting CPUs of " + handle, e);
            }
        }

        return new AeNetworkSummary(handle, nodeCount, powered, storageTypes, craftingCpus, busyCpus);
    }

    private static AeNetworkDetails buildDetails(String handle, IGrid grid) {
        IEnergyGrid energyGrid = getCache(grid, IEnergyGrid.class);
        boolean powered = false;
        AeEnergyInfo energyInfo = AeEnergyInfo.empty();
        if (energyGrid != null) {
            try {
                powered = energyGrid.isNetworkPowered();
                energyInfo = new AeEnergyInfo(
                    energyGrid.getStoredPower(),
                    energyGrid.getMaxStoredPower(),
                    energyGrid.getAvgPowerUsage(),
                    energyGrid.getAvgPowerInjection());
            } catch (RuntimeException e) {
                BeaMod.LOG.warn("ae.inspect: failed to read energy of " + handle, e);
            }
        }

        List<AeNodeInfo> nodeInfos = new ArrayList<AeNodeInfo>();
        try {
            IReadOnlyCollection<IGridNode> nodes = grid.getNodes();
            if (nodes != null) {
                for (IGridNode node : nodes) {
                    try {
                        AeNodeInfo info = buildNode(node);
                        if (info != null) nodeInfos.add(info);
                    } catch (RuntimeException e) {
                        BeaMod.LOG.warn("ae.inspect: failed to read grid node of " + handle, e);
                    }
                }
            }
        } catch (RuntimeException e) {
            BeaMod.LOG.warn("ae.inspect: failed to enumerate nodes of " + handle, e);
        }
        Collections.sort(nodeInfos, new Comparator<AeNodeInfo>() {

            @Override
            public int compare(AeNodeInfo a, AeNodeInfo b) {
                int cmp = Integer.compare(a.pos.dim, b.pos.dim);
                if (cmp != 0) return cmp;
                cmp = Integer.compare(a.pos.x, b.pos.x);
                if (cmp != 0) return cmp;
                cmp = Integer.compare(a.pos.y, b.pos.y);
                if (cmp != 0) return cmp;
                cmp = Integer.compare(a.pos.z, b.pos.z);
                if (cmp != 0) return cmp;
                cmp = a.type.compareTo(b.type);
                if (cmp != 0) return cmp;
                return a.name.compareTo(b.name);
            }
        });

        List<ItemStackData> rawStorage = new ArrayList<ItemStackData>();
        IStorageGrid storage = getCache(grid, IStorageGrid.class);
        if (storage != null) {
            try {
                IMEMonitor<IAEItemStack> monitor = storage.getItemInventory();
                if (monitor != null) {
                    IItemList<IAEItemStack> list = monitor.getStorageList();
                    if (list != null) {
                        for (IAEItemStack stack : list) {
                            if (stack == null || stack.getStackSize() <= 0) continue;
                            try {
                                ItemStackData data = AeItemConverter.fromAeItemStack(stack);
                                if (data != null) rawStorage.add(data);
                            } catch (RuntimeException e) {
                                BeaMod.LOG.warn("ae.inspect: failed to convert stored AE item", e);
                            }
                        }
                    }
                }
            } catch (RuntimeException e) {
                BeaMod.LOG.warn("ae.inspect: failed to read storage of " + handle, e);
            }
        }
        AeStorageInfo storageInfo = AeStorageInfo.aggregate(rawStorage);

        List<AeCraftingCpuInfo> cpuInfos = new ArrayList<AeCraftingCpuInfo>();
        ICraftingGrid crafting = getCache(grid, ICraftingGrid.class);
        if (crafting != null) {
            try {
                ImmutableSet<ICraftingCPU> cpus = crafting.getCpus();
                if (cpus != null) {
                    for (ICraftingCPU cpu : cpus) {
                        try {
                            cpuInfos.add(buildCpu(cpu));
                        } catch (RuntimeException e) {
                            BeaMod.LOG.warn("ae.inspect: failed to read crafting CPU of " + handle, e);
                        }
                    }
                }
            } catch (RuntimeException e) {
                BeaMod.LOG.warn("ae.inspect: failed to read crafting CPUs of " + handle, e);
            }
        }
        Collections.sort(cpuInfos, new Comparator<AeCraftingCpuInfo>() {

            @Override
            public int compare(AeCraftingCpuInfo a, AeCraftingCpuInfo b) {
                int cmp = a.name.compareTo(b.name);
                if (cmp != 0) return cmp;
                if (a.busy != b.busy) return a.busy ? -1 : 1;
                return Integer.compare(a.coProcessors, b.coProcessors);
            }
        });

        return new AeNetworkDetails(handle, powered, energyInfo, nodeInfos, storageInfo, cpuInfos);
    }

    private static AeNodeInfo buildNode(IGridNode node) {
        IGridBlock block = null;
        try {
            block = node.getGridBlock();
        } catch (RuntimeException e) {
            // leave block null, fall back to machine info
        }
        IGridHost machine = null;
        try {
            machine = node.getMachine();
        } catch (RuntimeException e) {
            // fall back to block machine below
        }
        if (machine == null && block != null) {
            try {
                machine = block.getMachine();
            } catch (RuntimeException e) {
                // leave null
            }
        }
        ItemStack representation = null;
        if (block != null) {
            try {
                representation = block.getMachineRepresentation();
            } catch (RuntimeException e) {
                representation = null;
            }
        }
        String reprName = stackName(representation);
        String type;
        if (machine != null) {
            String simple = machine.getClass()
                .getSimpleName();
            type = simple == null || simple.isEmpty() ? machine.getClass()
                .getName() : simple;
        } else {
            type = reprName;
        }
        if (type == null || type.isEmpty()) type = "unknown";

        Pos pos = new Pos(0, 0, 0, 0);
        if (block != null) {
            try {
                DimensionalCoord loc = block.getLocation();
                if (loc != null) {
                    pos = new Pos(loc.getDimension(), loc.x, loc.y, loc.z);
                }
            } catch (RuntimeException e) {
                // keep default position
            }
        }

        boolean active = false;
        boolean meetsChannels = false;
        try {
            active = node.isActive();
        } catch (RuntimeException e) {
            active = false;
        }
        try {
            meetsChannels = node.meetsChannelRequirements();
        } catch (RuntimeException e) {
            meetsChannels = false;
        }

        List<String> flags = new ArrayList<String>();
        if (block != null) {
            try {
                EnumSet<GridFlags> gridFlags = block.getFlags();
                if (gridFlags != null) {
                    for (GridFlags flag : gridFlags) {
                        if (flag != null) flags.add(flag.name());
                    }
                }
            } catch (RuntimeException e) {
                // leave flags empty
            }
        }
        return new AeNodeInfo(type, reprName, pos, active, meetsChannels, flags);
    }

    private static AeCraftingCpuInfo buildCpu(ICraftingCPU cpu) {
        String name;
        try {
            name = cpu.getName();
        } catch (RuntimeException e) {
            name = "";
        }
        boolean busy;
        try {
            busy = cpu.isBusy();
        } catch (RuntimeException e) {
            busy = false;
        }
        int coProcessors;
        try {
            coProcessors = cpu.getCoProcessors();
        } catch (RuntimeException e) {
            coProcessors = 0;
        }
        long availableStorage;
        try {
            availableStorage = cpu.getAvailableStorage();
        } catch (RuntimeException e) {
            availableStorage = 0L;
        }
        Long usedStorage = null;
        long startCount = 0L;
        long remainingCount = 0L;
        if (busy) {
            try {
                usedStorage = cpu.getUsedStorage();
            } catch (RuntimeException e) {
                usedStorage = null;
            }
            try {
                startCount = cpu.getStartItemCount();
            } catch (RuntimeException e) {
                startCount = 0L;
            }
            try {
                remainingCount = cpu.getRemainingItemCount();
            } catch (RuntimeException e) {
                remainingCount = 0L;
            }
        }
        ItemStackData finalOutput = null;
        try {
            IAEItemStack output = cpu.getFinalOutput();
            if (output != null && output.getStackSize() > 0) {
                finalOutput = AeItemConverter.fromAeItemStack(output);
            }
        } catch (RuntimeException e) {
            finalOutput = null;
        }
        return new AeCraftingCpuInfo(
            name,
            busy,
            coProcessors,
            availableStorage,
            usedStorage,
            startCount,
            remainingCount,
            finalOutput);
    }

    private static String stackName(ItemStack stack) {
        if (stack == null) return "";
        try {
            String name = stack.getDisplayName();
            return name == null ? "" : name;
        } catch (RuntimeException e) {
            return "";
        }
    }
}
