package com.koracan.tea.mc;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;

import net.minecraft.block.Block;
import net.minecraft.block.BlockChest;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.inventory.IInventory;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.management.ServerConfigurationManager;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.ChatComponentText;
import net.minecraft.world.World;
import net.minecraft.world.WorldServer;

import com.koracan.tea.TeaMod;
import com.koracan.tea.chat.ChatGateway;
import com.koracan.tea.model.ContainerAccess;
import com.koracan.tea.model.ContainerRef;
import com.koracan.tea.model.ErrorCodes;
import com.koracan.tea.model.MachineState;
import com.koracan.tea.model.Pos;
import com.koracan.tea.model.TeaException;
import com.koracan.tea.model.WorldGateway;

import gregtech.api.interfaces.metatileentity.IMetaTileEntity;
import gregtech.api.interfaces.tileentity.IGregTechTileEntity;
import gregtech.api.metatileentity.BaseMetaPipeEntity;
import gregtech.api.metatileentity.MetaPipeEntity;
import gregtech.api.metatileentity.implementations.MTEHatch;
import gregtech.api.metatileentity.implementations.MTEMultiBlockBase;

/**
 * {@link WorldGateway} over the live MinecraftServer worlds. All methods run on the server tick thread.
 *
 * <p>
 * Discovery walks {@code World.loadedTileEntityList} of every loaded dimension. Top-level containers are vanilla
 * {@link IInventory} tile entities (kind chest/container) and GT meta tile entities (kind machine/multiblock). GT
 * pipes,
 * cables, hatches/buses and AE tiles are not listed top-level; hatches/buses are reachable through their multiblock's
 * physical part handles.
 */
public class McWorldGateway implements WorldGateway, ChatGateway {

    /**
     * How often the loaded tile index is rebuilt; explicit invalidation makes world-mutating debug commands immediate.
     */
    private static final long STRUCTURE_REFRESH_TICKS = 20L;
    /** Machine state (progress/fluids) is refreshed on the watcher's 5 tick cadence without rescanning the world. */
    private static final long MACHINE_STATE_REFRESH_TICKS = 5L;

    private final McHandleRegistry registry;
    private List<CachedTile> cachedTiles = null;
    private List<ContainerRef> cachedRefs = null;
    private long lastStructureTick = Long.MIN_VALUE;
    private long lastMachineStateTick = Long.MIN_VALUE;
    private int machineCount = 0;

    public McWorldGateway() {
        this(new McHandleRegistry());
    }

    public McWorldGateway(McHandleRegistry registry) {
        this.registry = registry == null ? new McHandleRegistry() : registry;
    }

    public McHandleRegistry registry() {
        return registry;
    }

    @Override
    public long gameTime() {
        MinecraftServer server = MinecraftServer.getServer();
        if (server == null) return 0L;
        World world = server.getEntityWorld();
        if (world == null && server.worldServers != null && server.worldServers.length > 0) {
            world = server.worldServers[0];
        }
        return world == null ? 0L : world.getTotalWorldTime();
    }

    @Override
    public int onlinePlayerCount() {
        MinecraftServer server = MinecraftServer.getServer();
        if (server == null) return 0;
        ServerConfigurationManager manager = server.getConfigurationManager();
        if (manager == null || manager.playerEntityList == null) return 0;
        return manager.playerEntityList.size();
    }

    @Override
    public void broadcast(String line) {
        MinecraftServer server = MinecraftServer.getServer();
        if (server == null || line == null) return;
        ServerConfigurationManager manager = server.getConfigurationManager();
        if (manager == null || manager.playerEntityList == null) return;
        ChatComponentText component = new ChatComponentText(line);
        for (Object entry : manager.playerEntityList) {
            if (entry instanceof EntityPlayerMP) {
                ((EntityPlayerMP) entry).addChatMessage(component);
            }
        }
    }

    @Override
    public List<ContainerRef> listLoaded() {
        long now = cacheTick();
        if (needsStructureRefresh(now)) {
            refreshStructure(now);
        } else if (machineCount > 0 && (lastMachineStateTick == Long.MIN_VALUE || now < lastMachineStateTick
            || now - lastMachineStateTick >= MACHINE_STATE_REFRESH_TICKS)) {
                refreshMachineStates(now);
            }
        if (cachedRefs == null) return new ArrayList<ContainerRef>();
        return new ArrayList<ContainerRef>(cachedRefs);
    }

    @Override
    public ContainerAccess open(String handle) throws TeaException {
        if (handle == null || handle.isEmpty()) {
            throw new TeaException(ErrorCodes.UNKNOWN_HANDLE, "Unknown handle: " + handle);
        }
        McHandleRegistry.Registration reg = registry.resolve(handle);
        if (reg == null) {
            long now = cacheTick();
            if (needsStructureRefresh(now)) refreshStructure(now);
            reg = registry.resolve(handle);
        }
        if (reg == null) {
            throw new TeaException(ErrorCodes.UNKNOWN_HANDLE, "Unknown handle: " + handle);
        }
        Pos pos = reg.pos;
        MinecraftServer server = MinecraftServer.getServer();
        if (server == null) {
            throw new TeaException(ErrorCodes.NOT_LOADED, "Server is not running (handle " + handle + ")");
        }
        World world = findWorld(server, pos.dim);
        if (world == null) {
            throw new TeaException(
                ErrorCodes.NOT_LOADED,
                "Dimension " + pos.dim + " is not loaded (handle " + handle + " at " + pos + ")");
        }
        if (pos.y < 0 || pos.y >= 256 || !world.blockExists(pos.x, pos.y, pos.z)) {
            throw new TeaException(ErrorCodes.NOT_LOADED, "Chunk is not loaded for handle " + handle + " at " + pos);
        }
        TileEntity te = world.getTileEntity(pos.x, pos.y, pos.z);
        if (te == null || te.isInvalid() || !te.hasWorldObj()) {
            throw new TeaException(ErrorCodes.NOT_LOADED, "Tile entity is gone for handle " + handle + " at " + pos);
        }
        ContainerAccess access;
        try {
            access = McAccessBuilder.buildOpenAccess(handle, pos, te);
        } catch (RuntimeException e) {
            throw new TeaException(
                ErrorCodes.INTERNAL,
                "Failed to build access for handle " + handle + " at " + pos + ": " + e,
                e);
        }
        if (access == null) {
            throw new TeaException(
                ErrorCodes.NOT_LOADED,
                "Tile entity at " + pos + " is not a supported container/machine (handle " + handle + ")");
        }
        return access;
    }

    @Override
    public Optional<ContainerAccess> openIfPresent(String handle) {
        try {
            return Optional.of(open(handle));
        } catch (TeaException e) {
            if (e.code == ErrorCodes.UNKNOWN_HANDLE || e.code == ErrorCodes.NOT_LOADED) {
                return Optional.empty();
            }
            throw e;
        }
    }

    // ---------------------------------------------------------------------
    // Scanning
    // ---------------------------------------------------------------------

    /** Discards the cached loaded-tile index so the next listing/open rebuilds it immediately. */
    public void invalidate() {
        cachedTiles = null;
        cachedRefs = null;
        lastStructureTick = Long.MIN_VALUE;
        lastMachineStateTick = Long.MIN_VALUE;
        machineCount = 0;
        registry.clear();
    }

    private long cacheTick() {
        try {
            return gameTime();
        } catch (RuntimeException e) {
            return 0L;
        }
    }

    private boolean needsStructureRefresh(long now) {
        if (cachedTiles == null || cachedRefs == null || lastStructureTick == Long.MIN_VALUE) return true;
        if (now < lastStructureTick) return true;
        return now - lastStructureTick >= STRUCTURE_REFRESH_TICKS;
    }

    private void refreshStructure(long now) {
        List<CachedTile> entries = new ArrayList<CachedTile>();
        List<ContainerRef> refs = new ArrayList<ContainerRef>();
        registry.clear();
        int machines = 0;
        Set<String> seen = new HashSet<String>();
        MinecraftServer server = MinecraftServer.getServer();
        if (server != null && server.worldServers != null) {
            for (WorldServer world : server.worldServers) {
                if (world == null || world.isRemote) continue;
                int dim = world.provider.dimensionId;
                List<TileEntity> tiles = snapshotTiles(world);
                for (TileEntity te : tiles) {
                    if (te == null || te.isInvalid() || !te.hasWorldObj()) continue;
                    Pos pos = new Pos(dim, te.xCoord, te.yCoord, te.zCoord);
                    ContainerRef ref;
                    try {
                        ref = scanTile(te, pos);
                    } catch (RuntimeException e) {
                        // A broken modded tile entity must not break listing of everything else.
                        ref = null;
                    }
                    if (ref == null || !seen.add(ref.handle)) continue;
                    boolean machine = ref.isMachine();
                    if (machine) machines++;
                    entries.add(new CachedTile(ref.handle, ref.kind, ref.name, ref.pos, machine));
                    refs.add(ref);
                }
            }
        }
        cachedTiles = entries;
        cachedRefs = refs;
        machineCount = machines;
        lastStructureTick = now;
        lastMachineStateTick = now;
    }

    private void refreshMachineStates(long now) {
        List<CachedTile> tiles = cachedTiles;
        if (tiles == null) return;
        List<ContainerRef> refs = new ArrayList<ContainerRef>(tiles.size());
        for (CachedTile tile : tiles) {
            MachineState state = tile.machine ? liveMachineState(tile.pos) : null;
            refs.add(new ContainerRef(tile.handle, tile.kind, tile.name, tile.pos, state));
        }
        cachedRefs = refs;
        lastMachineStateTick = now;
    }

    private static MachineState liveMachineState(Pos pos) {
        MinecraftServer server = MinecraftServer.getServer();
        if (server == null) return null;
        World world = findWorld(server, pos.dim);
        if (world == null || pos.y < 0 || pos.y >= 256 || !world.blockExists(pos.x, pos.y, pos.z)) return null;
        TileEntity te = world.getTileEntity(pos.x, pos.y, pos.z);
        if (!(te instanceof IGregTechTileEntity)) return null;
        IGregTechTileEntity base = (IGregTechTileEntity) te;
        IMetaTileEntity mte = base.getMetaTileEntity();
        if (mte == null) return null;
        try {
            if (mte instanceof MTEMultiBlockBase) return McAccessBuilder.multiBlockState(base, (MTEMultiBlockBase) mte);
            return McAccessBuilder.machineState(base, mte);
        } catch (RuntimeException e) {
            return null;
        }
    }

    private static final class CachedTile {

        final String handle;
        final String kind;
        final String name;
        final Pos pos;
        final boolean machine;

        CachedTile(String handle, String kind, String name, Pos pos, boolean machine) {
            this.handle = handle;
            this.kind = kind;
            this.name = name;
            this.pos = pos;
            this.machine = machine;
        }
    }

    private static List<TileEntity> snapshotTiles(World world) {
        java.util.LinkedHashSet<TileEntity> all = new java.util.LinkedHashSet<TileEntity>();
        try {
            all.addAll(world.loadedTileEntityList);
        } catch (RuntimeException e) {
            TeaMod.LOG.debug("world gateway: failed to list loaded tile entities", e);
        }
        // Tiles whose canUpdate() is false (for example AE tiles) are not in loadedTileEntityList; scan the loaded
        // chunks' tile entity maps as well so generic containers are not missed.
        try {
            net.minecraft.world.gen.ChunkProviderServer provider = null;
            if (world instanceof WorldServer) {
                net.minecraft.world.chunk.IChunkProvider cp = ((WorldServer) world).getChunkProvider();
                if (cp instanceof net.minecraft.world.gen.ChunkProviderServer) {
                    provider = (net.minecraft.world.gen.ChunkProviderServer) cp;
                }
            }
            if (provider != null && provider.loadedChunks != null) {
                for (net.minecraft.world.chunk.Chunk chunk : provider.loadedChunks) {
                    if (chunk == null || chunk.chunkTileEntityMap == null) continue;
                    for (TileEntity te : chunk.chunkTileEntityMap.values()) {
                        if (te != null) all.add(te);
                    }
                }
            }
        } catch (RuntimeException e) {
            TeaMod.LOG.debug("world gateway: failed to scan loaded chunk tile entities", e);
        }
        return new ArrayList<TileEntity>(all);
    }

    /**
     * Registers a tile entity in the handle registry and returns its listing entry when it is a top-level container or
     * machine. Returns null for tiles that are not listed top-level (parts, pipes, AE tiles, unsupported tiles).
     */
    private ContainerRef scanTile(TileEntity te, Pos pos) {
        if (te == null || te.isInvalid() || !te.hasWorldObj()) return null;
        if (te instanceof BaseMetaPipeEntity) return null;
        if (te instanceof IGregTechTileEntity) {
            IGregTechTileEntity base = (IGregTechTileEntity) te;
            IMetaTileEntity mte = base.getMetaTileEntity();
            if (mte == null) return null;
            if (mte instanceof MetaPipeEntity) return null;
            if (mte instanceof MTEHatch) {
                registry.registerPart(pos, McAccessBuilder.partKind(mte));
                return null;
            }
            if (mte instanceof MTEMultiBlockBase) {
                registry.registerMachine(pos, "multiblock");
                registry.registerPart(pos, "controller");
                String handle = McHandleRegistry.machineHandle(pos);
                String name = McAccessBuilder.gtName(mte);
                MachineState state = McAccessBuilder.multiBlockState(base, (MTEMultiBlockBase) mte);
                return new ContainerRef(handle, "multiblock", name, pos, state);
            }
            boolean hasItems = base.getSizeInventory() > 0;
            boolean hasFluid = McMteFluidPorts.hasMteFluid(mte);
            if (!hasItems && !hasFluid) return null;
            String kind = hasItems ? "machine" : "fluid";
            registry.registerMachine(pos, kind);
            registry.registerPart(pos, "controller");
            String handle = McHandleRegistry.machineHandle(pos);
            String name = McAccessBuilder.gtName(mte);
            MachineState state = hasItems ? McAccessBuilder.machineState(base, mte) : null;
            return new ContainerRef(handle, kind, name, pos, state);
        }
        if (McAccessBuilder.isAeTile(te)) return null;
        boolean inventory = te instanceof IInventory;
        boolean fluid = McFluidPorts.isFluidTile(te);
        if (!inventory && !fluid) return null;
        if (inventory) {
            Block block = te.getBlockType();
            String kind = block instanceof BlockChest ? "chest" : "container";
            String name = McAccessBuilder.inventoryName((IInventory) te, te);
            String handle = McHandleRegistry.containerHandle(pos);
            registry.registerContainer(pos, kind);
            return new ContainerRef(handle, kind, name, pos, null);
        }
        String handle = McHandleRegistry.containerHandle(pos);
        String name = McAccessBuilder.tileName(te);
        registry.registerContainer(pos, "fluid");
        return new ContainerRef(handle, "fluid", name, pos, null);
    }

    private static World findWorld(MinecraftServer server, int dim) {
        if (server.worldServers == null) return null;
        for (WorldServer world : server.worldServers) {
            if (world != null && world.provider != null && world.provider.dimensionId == dim) {
                return world;
            }
        }
        return null;
    }
}
