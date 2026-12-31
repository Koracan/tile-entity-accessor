package com.koracan.tea.ae;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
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
import net.minecraft.world.World;
import net.minecraft.world.WorldServer;
import net.minecraftforge.common.util.ForgeDirection;

import com.koracan.tea.TeaMod;
import com.koracan.tea.ThrottledLog;
import com.koracan.tea.model.ErrorCodes;
import com.koracan.tea.model.Pos;
import com.koracan.tea.model.TeaException;

import appeng.api.networking.IGrid;
import appeng.api.networking.IGridBlock;
import appeng.api.networking.IGridHost;
import appeng.api.networking.IGridNode;
import appeng.api.parts.IPart;
import appeng.api.parts.IPartHost;
import appeng.api.util.DimensionalCoord;
import appeng.api.util.IReadOnlyCollection;

/**
 * Cached discovery of AE grids and nodes across all loaded worlds. Grids are deduplicated by grid UUID; nodes are
 * indexed by their stable {@code p-<16hex>} handle derived from (dim,x,y,z,side). Discovery is refreshed explicitly
 * (ae.list), on TTL expiry, or once when a requested handle/position is unknown. All access is tick-thread only.
 */
public final class AeNetworkIndex {

    private static final long CACHE_TTL_MS = 1000L;
    private static final ThrottledLog AE_WARN = new ThrottledLog();

    private final Supplier<MinecraftServer> serverSupplier;
    private Map<String, GridEntry> gridsByHandle = new LinkedHashMap<String, GridEntry>();
    private Map<UUID, GridEntry> gridsById = new LinkedHashMap<UUID, GridEntry>();
    private Map<String, AeNodeRef> nodesByHandle = new LinkedHashMap<String, AeNodeRef>();
    private Map<NodeKey, AeNodeRef> nodesByKey = new HashMap<NodeKey, AeNodeRef>();
    private Map<PosKey, List<AeNodeRef>> nodesByPos = new HashMap<PosKey, List<AeNodeRef>>();
    private long lastRefreshMillis = 0L;
    private boolean refreshedOnce = false;

    public AeNetworkIndex() {
        this(new Supplier<MinecraftServer>() {

            @Override
            public MinecraftServer get() {
                return MinecraftServer.getServer();
            }
        });
    }

    public AeNetworkIndex(Supplier<MinecraftServer> serverSupplier) {
        if (serverSupplier == null) throw new IllegalArgumentException("serverSupplier must not be null");
        this.serverSupplier = serverSupplier;
    }

    public static final class GridEntry {

        public final UUID id;
        public final String handle;
        public final IGrid grid;

        public GridEntry(UUID id, String handle, IGrid grid) {
            this.id = id;
            this.handle = handle == null || handle.isEmpty() ? AeHandles.networkHandle(id) : handle;
            this.grid = grid;
        }

        public GridEntry(UUID id, IGrid grid) {
            this(id, AeHandles.networkHandle(id), grid);
        }
    }

    /** Refreshes discovery and returns all grids deterministically ordered by handle. */
    public List<GridEntry> listGrids() {
        refresh();
        List<GridEntry> entries = new ArrayList<GridEntry>(gridsByHandle.values());
        Collections.sort(entries, new Comparator<GridEntry>() {

            @Override
            public int compare(GridEntry a, GridEntry b) {
                return a.handle.compareTo(b.handle);
            }
        });
        return Collections.unmodifiableList(entries);
    }

    public IGrid resolveGrid(String networkHandle) throws TeaException {
        if (networkHandle == null || networkHandle.isEmpty()) {
            throw new TeaException(ErrorCodes.UNKNOWN_HANDLE, "Unknown AE network handle: " + networkHandle);
        }
        GridEntry entry = isCacheFresh() ? gridsByHandle.get(networkHandle) : null;
        if (entry == null || entry.grid == null || isGridEmpty(entry.grid)) {
            refresh();
            entry = gridsByHandle.get(networkHandle);
        }
        if (entry == null || entry.grid == null) {
            throw new TeaException(ErrorCodes.UNKNOWN_HANDLE, "Unknown AE network handle: " + networkHandle);
        }
        return entry.grid;
    }

    /** Live node list of one grid, deterministically ordered and defensively guarded per node. */
    public List<AeNodeRef> nodes(IGrid grid) {
        if (grid == null) return Collections.emptyList();
        List<AeNodeRef> result = new ArrayList<AeNodeRef>();
        Set<String> seen = new LinkedHashSet<String>();
        try {
            IReadOnlyCollection<IGridNode> gridNodes = grid.getNodes();
            if (gridNodes != null) {
                for (IGridNode node : gridNodes) {
                    if (node == null) continue;
                    try {
                        AeNodeRef ref = describeNode(grid, node);
                        if (ref != null && seen.add(ref.handle)) result.add(ref);
                    } catch (RuntimeException e) {
                        TeaMod.LOG.warn("ae index: failed to describe an AE grid node", e);
                    }
                }
            }
        } catch (RuntimeException e) {
            TeaMod.LOG.warn("ae index: failed to enumerate AE grid nodes", e);
        }
        Collections.sort(result, NODE_ORDER);
        return result;
    }

    public AeNodeRef resolveNode(String nodeHandle) throws TeaException {
        if (nodeHandle == null || nodeHandle.isEmpty()) {
            throw new TeaException(ErrorCodes.UNKNOWN_HANDLE, "Unknown AE node handle: " + nodeHandle);
        }
        AeNodeRef ref = isCacheFresh() ? nodesByHandle.get(nodeHandle) : null;
        if (ref == null || ref.node == null) {
            refresh();
            ref = nodesByHandle.get(nodeHandle);
        }
        if (ref == null) {
            throw new TeaException(ErrorCodes.UNKNOWN_HANDLE, "Unknown AE node handle: " + nodeHandle);
        }
        if (ref.node.getGrid() == null) {
            refresh();
            ref = nodesByHandle.get(nodeHandle);
            if (ref == null) {
                throw new TeaException(ErrorCodes.UNKNOWN_HANDLE, "Unknown AE node handle: " + nodeHandle);
            }
            if (ref.node.getGrid() == null) {
                throw new TeaException(ErrorCodes.NOT_LOADED, "AE node is not loaded: " + nodeHandle);
            }
        }
        return ref;
    }

    /** Returns the node at the position (optionally filtered by side ordinal), or null when absent. */
    public AeNodeRef nodeAt(int dim, int x, int y, int z, Integer side) {
        PosKey posKey = new PosKey(dim, x, y, z);
        if (side != null) {
            NodeKey key = new NodeKey(posKey, side.intValue());
            AeNodeRef ref = isCacheFresh() ? nodesByKey.get(key) : null;
            if (ref == null) {
                refresh();
                ref = nodesByKey.get(key);
            }
            return ref;
        }
        List<AeNodeRef> refs = isCacheFresh() ? nodesByPos.get(posKey) : null;
        if (refs == null || refs.isEmpty()) {
            refresh();
            refs = nodesByPos.get(posKey);
        }
        if (refs == null || refs.isEmpty()) return null;
        return refs.get(0);
    }

    /** All nodes at a block position, optionally filtered by side ordinal, deterministically ordered. */
    public List<AeNodeRef> nodesAt(int dim, int x, int y, int z, Integer side) {
        PosKey posKey = new PosKey(dim, x, y, z);
        List<AeNodeRef> refs = isCacheFresh() ? nodesByPos.get(posKey) : null;
        if (refs == null || refs.isEmpty()) {
            refresh();
            refs = nodesByPos.get(posKey);
        }
        if (refs == null || refs.isEmpty()) return Collections.emptyList();
        List<AeNodeRef> result = new ArrayList<AeNodeRef>();
        for (AeNodeRef ref : refs) {
            if (ref == null) continue;
            if (side != null && ref.side != side.intValue()) continue;
            result.add(ref);
        }
        Collections.sort(result, NODE_ORDER);
        return result;
    }

    // ---------------------------------------------------------------------
    // Discovery / node description
    // ---------------------------------------------------------------------

    private void refresh() {
        Map<UUID, IGrid> found = discoverGrids();
        Map<String, GridEntry> newByHandle = new LinkedHashMap<String, GridEntry>();
        Map<UUID, GridEntry> newById = new LinkedHashMap<UUID, GridEntry>();
        for (Map.Entry<UUID, IGrid> entry : found.entrySet()) {
            if (entry.getKey() == null || entry.getValue() == null) continue;
            String handle = AeHandles.networkHandle(entry.getKey());
            GridEntry ge = new GridEntry(entry.getKey(), handle, entry.getValue());
            newByHandle.put(handle, ge);
            newById.put(entry.getKey(), ge);
        }

        Map<String, AeNodeRef> newNodesByHandle = new LinkedHashMap<String, AeNodeRef>();
        Map<NodeKey, AeNodeRef> newNodesByKey = new HashMap<NodeKey, AeNodeRef>();
        Map<PosKey, List<AeNodeRef>> newNodesByPos = new HashMap<PosKey, List<AeNodeRef>>();
        for (GridEntry ge : newByHandle.values()) {
            try {
                IReadOnlyCollection<IGridNode> gridNodes = ge.grid.getNodes();
                if (gridNodes == null) continue;
                for (IGridNode node : gridNodes) {
                    if (node == null) continue;
                    try {
                        AeNodeRef ref = describeNode(ge.grid, node);
                        if (ref == null) continue;
                        newNodesByHandle.put(ref.handle, ref);
                        newNodesByKey.put(new NodeKey(new PosKey(ref.pos), ref.side), ref);
                        PosKey posKey = new PosKey(ref.pos);
                        List<AeNodeRef> list = newNodesByPos.get(posKey);
                        if (list == null) {
                            list = new ArrayList<AeNodeRef>();
                            newNodesByPos.put(posKey, list);
                        }
                        list.add(ref);
                    } catch (RuntimeException e) {
                        TeaMod.LOG.warn("ae index: failed to describe an AE grid node", e);
                    }
                }
            } catch (RuntimeException e) {
                TeaMod.LOG.warn("ae index: failed to enumerate nodes of grid " + ge.handle, e);
            }
        }
        for (List<AeNodeRef> list : newNodesByPos.values()) {
            Collections.sort(list, NODE_ORDER);
        }

        this.gridsByHandle = newByHandle;
        this.gridsById = newById;
        this.nodesByHandle = newNodesByHandle;
        this.nodesByKey = newNodesByKey;
        this.nodesByPos = newNodesByPos;
        this.lastRefreshMillis = System.currentTimeMillis();
        this.refreshedOnce = true;
    }

    private boolean isCacheFresh() {
        if (!refreshedOnce) return false;
        long elapsed = System.currentTimeMillis() - lastRefreshMillis;
        return elapsed >= 0L && elapsed < CACHE_TTL_MS;
    }

    private Map<UUID, IGrid> discoverGrids() {
        Map<UUID, IGrid> grids = new LinkedHashMap<UUID, IGrid>();
        MinecraftServer server = serverSupplier.get();
        if (server == null) return grids;
        WorldServer[] worlds = server.worldServers;
        if (worlds == null) return grids;
        for (WorldServer world : worlds) {
            if (world == null) continue;
            Set<TileEntity> tiles = new LinkedHashSet<TileEntity>();
            try {
                if (world.loadedTileEntityList != null) tiles.addAll(world.loadedTileEntityList);
            } catch (RuntimeException e) {
                TeaMod.LOG.debug("ae index: failed to list loaded tile entities", e);
            }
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
                TeaMod.LOG.debug("ae index: failed to list loaded chunks", e);
            }
            for (TileEntity te : tiles) {
                try {
                    collectTile(te, grids);
                } catch (RuntimeException e) {
                    TeaMod.LOG.warn("ae index: failed to inspect tile entity " + te, e);
                }
            }
        }
        return grids;
    }

    private static void collectTile(TileEntity te, Map<UUID, IGrid> grids) {
        if (te == null) return;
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
                        TeaMod.LOG.debug("ae index: failed to read AE part node", e);
                    }
                }
            }
        }
        for (IGridNode node : nodes) {
            if (node == null) continue;
            IGrid grid = null;
            try {
                grid = node.getGrid();
            } catch (RuntimeException e) {
                TeaMod.LOG.debug("ae index: failed to read AE node grid", e);
            }
            if (grid == null) continue;
            UUID id;
            try {
                id = grid.getId();
            } catch (RuntimeException e) {
                continue;
            }
            if (id != null && !grids.containsKey(id)) grids.put(id, grid);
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

    AeNodeRef describeNode(IGrid grid, IGridNode node) {
        if (node == null) return null;
        IGridBlock block = null;
        try {
            block = node.getGridBlock();
        } catch (RuntimeException e) {
            AE_WARN.warn("ae index: failed to read AE node grid block", e);
            block = null;
        }
        IGridHost machine = null;
        try {
            machine = node.getMachine();
        } catch (RuntimeException e) {
            AE_WARN.warn("ae index: failed to read AE node machine", e);
            machine = null;
        }
        if (machine == null && block != null) {
            try {
                machine = block.getMachine();
            } catch (RuntimeException e) {
                AE_WARN.warn("ae index: failed to read AE grid block machine", e);
                machine = null;
            }
        }
        ItemStack representation = null;
        if (block != null) {
            try {
                representation = block.getMachineRepresentation();
            } catch (RuntimeException e) {
                AE_WARN.warn("ae index: failed to read AE machine representation", e);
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
        DimensionalCoord loc = null;
        if (block != null) {
            try {
                loc = block.getLocation();
                if (loc != null) pos = new Pos(loc.getDimension(), loc.x, loc.y, loc.z);
            } catch (RuntimeException e) {
                AE_WARN.warn("ae index: failed to read AE node location", e);
            }
        }
        int side = machine == null ? -1 : detectSide(machine, loc);
        IGrid effectiveGrid = grid;
        if (effectiveGrid == null) {
            try {
                effectiveGrid = node.getGrid();
            } catch (RuntimeException e) {
                AE_WARN.warn("ae index: failed to read AE node grid", e);
                effectiveGrid = null;
            }
        }
        return new AeNodeRef(
            AeHandles.nodeHandle(pos.dim, pos.x, pos.y, pos.z, side),
            pos,
            side,
            effectiveGrid,
            node,
            machine,
            type,
            reprName);
    }

    private int detectSide(IGridHost machine, DimensionalCoord loc) {
        if (!(machine instanceof IPart)) return -1;
        try {
            World world = loc == null ? null : loc.getWorld();
            if (world == null && loc != null) world = findWorld(loc.getDimension());
            if (world != null && loc != null) {
                TileEntity te = world.getTileEntity(loc.x, loc.y, loc.z);
                if (te instanceof IPartHost) {
                    IPartHost host = (IPartHost) te;
                    for (ForgeDirection dir : ForgeDirection.values()) {
                        try {
                            if (host.getPart(dir) == machine) return dir.ordinal();
                        } catch (RuntimeException e) {
                            TeaMod.LOG.debug("ae index: failed to inspect AE part side", e);
                        }
                    }
                }
            }
        } catch (RuntimeException e) {
            TeaMod.LOG.debug("ae index: failed to resolve AE part side from world", e);
        }
        try {
            Method getSide = machine.getClass()
                .getMethod("getSide");
            if (getSide.getReturnType() == ForgeDirection.class) {
                Object value = getSide.invoke(machine);
                if (value instanceof ForgeDirection) return ((ForgeDirection) value).ordinal();
            }
        } catch (Exception e) {
            AE_WARN.warn("ae index: AE part side lookup failed", e);
        }
        return -1;
    }

    private World findWorld(int dim) {
        MinecraftServer server = serverSupplier.get();
        if (server == null || server.worldServers == null) return null;
        for (WorldServer world : server.worldServers) {
            if (world != null && world.provider != null && world.provider.dimensionId == dim) return world;
        }
        return null;
    }

    private static boolean isGridEmpty(IGrid grid) {
        try {
            return grid.isEmpty();
        } catch (RuntimeException e) {
            return false;
        }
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

    private static final Comparator<AeNodeRef> NODE_ORDER = new Comparator<AeNodeRef>() {

        @Override
        public int compare(AeNodeRef a, AeNodeRef b) {
            int cmp = Integer.compare(a.pos.dim, b.pos.dim);
            if (cmp != 0) return cmp;
            cmp = Integer.compare(a.pos.x, b.pos.x);
            if (cmp != 0) return cmp;
            cmp = Integer.compare(a.pos.y, b.pos.y);
            if (cmp != 0) return cmp;
            cmp = Integer.compare(a.pos.z, b.pos.z);
            if (cmp != 0) return cmp;
            cmp = Integer.compare(a.side, b.side);
            if (cmp != 0) return cmp;
            cmp = a.type.compareTo(b.type);
            if (cmp != 0) return cmp;
            return a.handle.compareTo(b.handle);
        }
    };

    private static final class PosKey {

        final int dim;
        final int x;
        final int y;
        final int z;

        PosKey(Pos pos) {
            this(pos.dim, pos.x, pos.y, pos.z);
        }

        PosKey(int dim, int x, int y, int z) {
            this.dim = dim;
            this.x = x;
            this.y = y;
            this.z = z;
        }

        @Override
        public boolean equals(Object o) {
            if (this == o) return true;
            if (!(o instanceof PosKey)) return false;
            PosKey other = (PosKey) o;
            return dim == other.dim && x == other.x && y == other.y && z == other.z;
        }

        @Override
        public int hashCode() {
            int h = dim;
            h = 31 * h + x;
            h = 31 * h + y;
            h = 31 * h + z;
            return h;
        }
    }

    private static final class NodeKey {

        final PosKey pos;
        final int side;

        NodeKey(PosKey pos, int side) {
            this.pos = pos;
            this.side = side;
        }

        @Override
        public boolean equals(Object o) {
            if (this == o) return true;
            if (!(o instanceof NodeKey)) return false;
            NodeKey other = (NodeKey) o;
            return side == other.side && pos.equals(other.pos);
        }

        @Override
        public int hashCode() {
            return 31 * pos.hashCode() + side;
        }
    }
}
