package com.koracan.tea.ae;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;

import com.koracan.tea.TeaMod;
import com.koracan.tea.model.ErrorCodes;
import com.koracan.tea.model.TeaException;

import appeng.api.networking.GridFlags;
import appeng.api.networking.IGrid;
import appeng.api.networking.IGridBlock;
import appeng.api.networking.IGridConnection;
import appeng.api.networking.IGridNode;
import appeng.api.networking.crafting.ICraftingCPU;
import appeng.api.networking.crafting.ICraftingGrid;
import appeng.api.networking.energy.IEnergyGrid;
import appeng.api.networking.storage.IStorageGrid;
import appeng.api.storage.IMEMonitor;
import appeng.api.storage.data.IAEStack;
import appeng.api.storage.data.IAEStackType;
import appeng.api.storage.data.IItemList;
import appeng.api.util.IReadOnlyCollection;
import appeng.util.item.AEFluidStackType;
import appeng.util.item.AEItemStackType;

/** AE2 adapter for the pure {@link AeNetworkService}, backed by the cached {@link AeNetworkIndex}. */
public final class Ae2NetworkReadAccess implements AeNetworkReadAccess {

    private final AeNetworkIndex index;

    public Ae2NetworkReadAccess(AeNetworkIndex index) {
        if (index == null) throw new IllegalArgumentException("index must not be null");
        this.index = index;
    }

    @Override
    public List<AeNetworkSummary> listNetworks() {
        List<AeNetworkSummary> summaries = new ArrayList<AeNetworkSummary>();
        List<AeNetworkIndex.GridEntry> grids = index.listGrids();
        for (AeNetworkIndex.GridEntry entry : grids) {
            if (entry == null || entry.grid == null) continue;
            try {
                summaries.add(summarize(entry));
            } catch (RuntimeException e) {
                TeaMod.LOG.warn("ae.list: failed to summarize AE grid " + entry.handle, e);
            }
        }
        return summaries;
    }

    @Override
    public AeNetworkView readNetwork(String networkHandle) {
        IGrid grid = index.resolveGrid(networkHandle);
        String resolvedHandle = safeNetworkHandle(grid, networkHandle);
        List<AeNodeRef> refs = index.nodes(grid);
        Map<IGridNode, AeNodeRef> byNode = new IdentityHashMap<IGridNode, AeNodeRef>();
        Map<String, AeNodeRef> byHandle = new java.util.HashMap<String, AeNodeRef>();
        for (AeNodeRef ref : refs) {
            if (ref == null) continue;
            if (ref.node != null) byNode.put(ref.node, ref);
            byHandle.put(ref.handle, ref);
        }
        List<AeTopologyNode> topologyNodes = new ArrayList<AeTopologyNode>();
        for (AeNodeRef ref : refs) {
            if (ref == null) continue;
            try {
                topologyNodes.add(buildTopologyNode(grid, ref, byNode, byHandle));
            } catch (RuntimeException e) {
                TeaMod.LOG.warn("ae.network.get: failed to inspect node " + ref.handle, e);
            }
        }
        boolean powered = false;
        AeEnergyInfo energyInfo = AeEnergyInfo.empty();
        IEnergyGrid energyGrid = safeCache(grid, IEnergyGrid.class);
        if (energyGrid != null) {
            try {
                powered = energyGrid.isNetworkPowered();
            } catch (RuntimeException e) {
                powered = false;
            }
            try {
                energyInfo = new AeEnergyInfo(
                    energyGrid.getStoredPower(),
                    energyGrid.getMaxStoredPower(),
                    energyGrid.getAvgPowerUsage(),
                    energyGrid.getAvgPowerInjection());
            } catch (RuntimeException e) {
                TeaMod.LOG.warn("ae.network.get: failed to read energy of " + resolvedHandle, e);
            }
        }
        return new AeNetworkView(resolvedHandle, powered, energyInfo, topologyNodes);
    }

    @Override
    public AeResolveResult resolve(int dim, int x, int y, int z, Integer side) {
        List<AeNodeRef> refs = index.nodesAt(dim, x, y, z, side);
        if (refs.isEmpty()) {
            throw new TeaException(
                ErrorCodes.UNKNOWN_HANDLE,
                "No AE node at " + dim + ":" + x + "," + y + "," + z + (side == null ? "" : " side=" + side));
        }
        AeNodeRef first = refs.get(0);
        String networkHandle = safeNetworkHandle(first.grid, null);
        List<AeResolvedNode> nodes = new ArrayList<AeResolvedNode>();
        for (AeNodeRef ref : refs) {
            nodes.add(new AeResolvedNode(ref.handle, ref.pos, ref.side, ref.type, ref.name));
        }
        return new AeResolveResult(networkHandle, nodes);
    }

    private static AeNetworkSummary summarize(AeNetworkIndex.GridEntry entry) {
        IGrid grid = entry.grid;
        int nodeCount = 0;
        try {
            IReadOnlyCollection<IGridNode> nodes = grid.getNodes();
            if (nodes != null) nodeCount = nodes.size();
        } catch (RuntimeException e) {
            nodeCount = 0;
        }
        IEnergyGrid energy = safeCache(grid, IEnergyGrid.class);
        boolean powered = false;
        if (energy != null) {
            try {
                powered = energy.isNetworkPowered();
            } catch (RuntimeException e) {
                powered = false;
            }
        }
        IStorageGrid storage = safeCache(grid, IStorageGrid.class);
        int itemTypes = countStoredTypes(storage, AEItemStackType.ITEM_STACK_TYPE);
        int fluidTypes = countStoredTypes(storage, AEFluidStackType.FLUID_STACK_TYPE);
        int craftingCpus = 0;
        int busyCpus = 0;
        ICraftingGrid crafting = safeCache(grid, ICraftingGrid.class);
        if (crafting != null) {
            try {
                java.util.Set<ICraftingCPU> cpus = crafting.getCpus();
                if (cpus != null) {
                    for (ICraftingCPU cpu : cpus) {
                        if (cpu == null) continue;
                        craftingCpus++;
                        try {
                            if (cpu.isBusy()) busyCpus++;
                        } catch (RuntimeException e) {
                            TeaMod.LOG.debug("ae.list: failed to read crafting CPU state of " + entry.handle, e);
                        }
                    }
                }
            } catch (RuntimeException e) {
                TeaMod.LOG.warn("ae.list: failed to read crafting CPUs of " + entry.handle, e);
            }
        }
        return new AeNetworkSummary(entry.handle, powered, nodeCount, itemTypes, fluidTypes, craftingCpus, busyCpus);
    }

    private AeTopologyNode buildTopologyNode(IGrid grid, AeNodeRef ref, Map<IGridNode, AeNodeRef> byNode,
        Map<String, AeNodeRef> byHandle) {
        List<AeTopologyLink> links = new ArrayList<AeTopologyLink>();
        IGridNode node = ref.node;
        if (node != null) {
            IReadOnlyCollection<IGridConnection> connections = null;
            try {
                connections = node.getConnections();
            } catch (RuntimeException e) {
                connections = null;
            }
            if (connections != null) {
                for (IGridConnection connection : connections) {
                    if (connection == null) continue;
                    try {
                        IGridNode other = connection.getOtherSide(node);
                        if (other == null) other = connection.a() == node ? connection.b() : connection.a();
                        if (other == null) continue;
                        AeNodeRef target = byNode.get(other);
                        if (target == null) target = index.describeNode(grid, other);
                        if (target == null) continue;
                        byNode.put(other, target);
                        byHandle.put(target.handle, target);
                        Integer channels = null;
                        try {
                            channels = Integer.valueOf(connection.getUsedChannels());
                        } catch (RuntimeException e) {
                            channels = null;
                        }
                        links.add(new AeTopologyLink(target.handle, target.pos, target.side, channels));
                    } catch (RuntimeException e) {
                        TeaMod.LOG.debug("ae.network.get: failed to inspect AE connection of " + ref.handle, e);
                    }
                }
            }
        }
        List<String> flags = new ArrayList<String>();
        if (node != null) {
            try {
                IGridBlock block = node.getGridBlock();
                EnumSet<GridFlags> gridFlags = block == null ? null : block.getFlags();
                if (gridFlags != null) {
                    for (GridFlags flag : gridFlags) {
                        if (flag != null) flags.add(flag.name());
                    }
                }
            } catch (RuntimeException e) {
                TeaMod.LOG.debug("ae.network.get: failed to read grid flags of " + ref.handle, e);
            }
        }
        boolean active = false;
        boolean meetsChannel = false;
        if (node != null) {
            try {
                active = node.isActive();
            } catch (RuntimeException e) {
                active = false;
            }
            try {
                meetsChannel = node.meetsChannelRequirements();
            } catch (RuntimeException e) {
                meetsChannel = false;
            }
        }
        return new AeTopologyNode(
            ref.handle,
            ref.pos,
            ref.side,
            ref.type,
            ref.name,
            active,
            meetsChannel,
            flags,
            links);
    }

    private static String safeNetworkHandle(IGrid grid, String fallback) {
        if (grid != null) {
            try {
                java.util.UUID id = grid.getId();
                if (id != null) return AeHandles.networkHandle(id);
            } catch (RuntimeException e) {
                TeaMod.LOG.debug("ae.network.get: failed to read AE grid id", e);
            }
        }
        return fallback == null ? "" : fallback;
    }

    private static <C extends appeng.api.networking.IGridCache> C safeCache(IGrid grid, Class<C> cacheClass) {
        if (grid == null) return null;
        try {
            return grid.getCache(cacheClass);
        } catch (RuntimeException e) {
            return null;
        }
    }

    private static int countStoredTypes(IStorageGrid storage, IAEStackType<?> type) {
        if (storage == null) return 0;
        try {
            IMEMonitor<?> monitor = storage.getMEMonitor(type);
            if (monitor == null) return 0;
            IItemList<?> list = monitor.getStorageList();
            if (list == null) return 0;
            int count = 0;
            for (Object obj : list) {
                if (!(obj instanceof IAEStack)) continue;
                try {
                    if (((IAEStack<?>) obj).getStackSize() > 0) count++;
                } catch (RuntimeException e) {
                    TeaMod.LOG.debug("ae.list: failed to read stored AE stack size", e);
                }
            }
            return count;
        } catch (RuntimeException e) {
            return 0;
        }
    }
}
