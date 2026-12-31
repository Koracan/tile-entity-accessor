package com.koracan.tea.ae.craft;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.Iterator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.Future;

import net.minecraft.world.World;
import net.minecraftforge.common.util.ForgeDirection;

import com.google.common.collect.ImmutableSet;
import com.koracan.tea.TeaMod;
import com.koracan.tea.ThrottledLog;
import com.koracan.tea.ae.AeNetworkIndex;
import com.koracan.tea.ae.AeResourceJson;
import com.koracan.tea.ae.AeSystem;
import com.koracan.tea.ae.ResourceStack;
import com.koracan.tea.model.ErrorCodes;
import com.koracan.tea.model.ItemLookup;
import com.koracan.tea.model.TeaException;

import appeng.api.AEApi;
import appeng.api.config.Actionable;
import appeng.api.config.CraftingAllow;
import appeng.api.networking.IGrid;
import appeng.api.networking.IGridHost;
import appeng.api.networking.IGridNode;
import appeng.api.networking.crafting.ICraftingCPU;
import appeng.api.networking.crafting.ICraftingCallback;
import appeng.api.networking.crafting.ICraftingGrid;
import appeng.api.networking.crafting.ICraftingJob;
import appeng.api.networking.crafting.ICraftingLink;
import appeng.api.networking.crafting.ICraftingRequester;
import appeng.api.storage.data.IAEStack;
import appeng.api.storage.data.IItemList;
import appeng.api.util.AECableType;
import appeng.api.util.DimensionalCoord;
import appeng.me.cluster.implementations.CraftingCPUCluster;
import appeng.tile.crafting.TileCraftingTile;

/**
 * AE2 adapter for crafting: starts tick-scheduled CraftingJobV2 simulations, submits jobs through a non-null
 * {@link ICraftingRequester} that returns crafted outputs as leftovers to the outer network handler, and derives
 * CPU handles.
 */
public final class Ae2CraftAccess implements AeCraftAccess {

    private static final ThrottledLog CRAFT_WARN = new ThrottledLog();
    private final AeNetworkIndex index;
    private final ItemLookup lookup;

    public Ae2CraftAccess(AeNetworkIndex index, ItemLookup lookup) {
        if (index == null) throw new IllegalArgumentException("index must not be null");
        this.index = index;
        this.lookup = lookup == null ? ItemLookup.empty() : lookup;
    }

    @Override
    public void beginSimulation(String networkHandle, CraftTarget target, final CraftSimulationCallback callback) {
        if (target == null) throw new IllegalArgumentException("target must not be null");
        if (callback == null) throw new IllegalArgumentException("callback must not be null");
        IGrid grid = index.resolveGrid(networkHandle);
        final ICraftingGrid craftingGrid = grid.getCache(ICraftingGrid.class);
        if (craftingGrid == null) {
            throw new TeaException(ErrorCodes.UNSUPPORTED, "AE network has no crafting grid: " + networkHandle);
        }
        World world = worldOf(grid);
        if (world == null) {
            throw new TeaException(ErrorCodes.BAD_STATE, "AE network has no loaded world for crafting");
        }
        if (!(target.payload instanceof IAEStack)) {
            throw new TeaException(ErrorCodes.INTERNAL, "Craft target is not an AE stack");
        }
        IAEStack<?> stack = (IAEStack<?>) target.payload;
        craftingGrid.beginCraftingJob(world, grid, AeSystem.source(), stack, new ICraftingCallback() {

            @Override
            public void calculationComplete(ICraftingJob job) {
                CraftPlanResult result;
                try {
                    result = classify(job, lookup);
                } catch (RuntimeException e) {
                    result = CraftPlanResult.failure(job, messageOf(e));
                }
                callback.onSimulationComplete(result);
            }
        });
    }

    @Override
    @SuppressWarnings({ "rawtypes", "unchecked" })
    public CraftSubmission submit(String networkHandle, CraftPlanResult simulation, String cpuHandle,
        CraftJobListener listener) {
        if (simulation == null) throw new IllegalArgumentException("simulation must not be null");
        IGrid grid = index.resolveGrid(networkHandle);
        ICraftingGrid craftingGrid = grid.getCache(ICraftingGrid.class);
        if (craftingGrid == null) {
            throw new TeaException(ErrorCodes.UNSUPPORTED, "AE network has no crafting grid: " + networkHandle);
        }
        if (!(simulation.job instanceof ICraftingJob)) {
            throw new TeaException(ErrorCodes.BAD_STATE, "Craft simulation is missing its AE job");
        }
        ICraftingJob job = (ICraftingJob) simulation.job;
        ICraftingCPU target = null;
        if (cpuHandle != null) {
            for (ICraftingCPU cpu : craftingGrid.getCpus()) {
                if (cpu != null && cpuHandle.equals(cpuId(cpu))) {
                    target = cpu;
                    break;
                }
            }
            if (target == null) {
                throw new TeaException(ErrorCodes.UNKNOWN_HANDLE, "Unknown crafting CPU handle: " + cpuHandle);
            }
        }
        IGridNode actionable = actionableNode(grid);
        if (actionable == null) {
            throw new TeaException(ErrorCodes.BAD_STATE, "AE network has no actionable node for crafting");
        }
        CraftingRequester requester = new CraftingRequester(actionable, listener);
        ICraftingLink link;
        try {
            link = craftingGrid.submitJob(job, requester, target, false, AeSystem.source(), false);
        } catch (RuntimeException e) {
            throw new TeaException(ErrorCodes.INTERNAL, "Crafting job submission failed: " + messageOf(e), e);
        }
        if (link == null) {
            throw new TeaException(ErrorCodes.BAD_STATE, "No eligible crafting CPU accepted the job");
        }
        String jobId = link.getCraftingID();
        if (jobId == null || jobId.isEmpty()) {
            try {
                link.cancel();
            } catch (RuntimeException e) {
                TeaMod.LOG.debug("ae craft: failed to cancel crafting link without job id", e);
            }
            throw new TeaException(ErrorCodes.INTERNAL, "Crafting link has no crafting id");
        }
        requester.bind(link);
        ICraftingCPU chosen = target;
        if (chosen == null) chosen = findCpuByLink(craftingGrid, jobId);
        if (chosen == null) {
            try {
                link.cancel();
            } catch (RuntimeException e) {
                TeaMod.LOG.debug("ae craft: failed to cancel crafting link without CPU", e);
            }
            throw new TeaException(ErrorCodes.INTERNAL, "Could not identify the crafting CPU that accepted the job");
        }
        CraftCpuInfo cpuInfo = describeCpu(chosen, lookup);
        return new CraftSubmission(jobId, cpuInfo, new Ae2JobHandle(link, chosen, lookup));
    }

    @Override
    public List<CraftCpuInfo> cpus(String networkHandle) {
        IGrid grid = index.resolveGrid(networkHandle);
        ICraftingGrid craftingGrid = grid.getCache(ICraftingGrid.class);
        List<CraftCpuInfo> out = new ArrayList<CraftCpuInfo>();
        if (craftingGrid == null) return out;
        for (ICraftingCPU cpu : craftingGrid.getCpus()) {
            if (cpu == null) continue;
            try {
                CraftCpuInfo info = describeCpu(cpu, lookup);
                if (info != null) out.add(info);
            } catch (RuntimeException e) {
                TeaMod.LOG.warn("ae craft: failed to read a crafting CPU", e);
            }
        }
        return out;
    }

    // ---------------------------------------------------------------------
    // Simulation classification / plan
    // ---------------------------------------------------------------------

    @SuppressWarnings("rawtypes")
    private static CraftPlanResult classify(ICraftingJob job, ItemLookup lookup) {
        if (job == null) return CraftPlanResult.failure(null, "crafting calculation produced no job");
        boolean cancelled = false;
        if (job instanceof Future) {
            try {
                cancelled = ((Future<?>) job).isCancelled();
            } catch (RuntimeException e) {
                CRAFT_WARN.warn("ae craft: failed to read crafting job cancelled state", e);
                cancelled = false;
            }
        }
        boolean simulation = false;
        try {
            simulation = job.isSimulation();
        } catch (RuntimeException e) {
            CRAFT_WARN.warn("ae craft: failed to read crafting job simulation flag", e);
            simulation = false;
        }
        String errorMessage = "";
        try {
            String message = job.getErrorMessage();
            if (message != null) errorMessage = message.trim();
        } catch (RuntimeException e) {
            CRAFT_WARN.warn("ae craft: failed to read crafting job error message", e);
            errorMessage = "";
        }
        long bytes = 0L;
        try {
            bytes = job.getByteTotal();
        } catch (RuntimeException e) {
            CRAFT_WARN.warn("ae craft: failed to read crafting job byte total", e);
            bytes = 0L;
        }
        List<ResourceStack> plan = planOf(job, lookup);
        if (cancelled || simulation) {
            String error = errorMessage;
            if (error.isEmpty()) {
                error = cancelled ? "crafting calculation failed" : "cannot craft: missing ingredients or patterns";
            }
            return new CraftPlanResult(job, false, bytes, error, plan);
        }
        return new CraftPlanResult(job, true, bytes, null, plan);
    }

    @SuppressWarnings("rawtypes")
    private static List<ResourceStack> planOf(ICraftingJob job, ItemLookup lookup) {
        List<ResourceStack> out = new ArrayList<ResourceStack>();
        try {
            IItemList<IAEStack<?>> list = AEApi.instance()
                .storage()
                .createAEStackList();
            if (list == null) return out;
            job.populatePlan(list);
            for (IAEStack<?> stack : list) {
                if (stack == null) continue;
                try {
                    IAEStack<?> rendered = stack;
                    if (rendered.getStackSize() <= 0) {
                        long requestable = rendered.getCountRequestable();
                        if (requestable <= 0) continue;
                        // ICraftingJob.populatePlan reports intermediate outputs as requestable-only (size 0);
                        // render them as positive ResourceStacks using the requestable amount.
                        rendered = rendered.copy();
                        rendered.setStackSize(requestable);
                    }
                    ResourceStack stackView = AeResourceJson.toResourceStack(rendered, false, lookup);
                    if (stackView != null) out.add(stackView);
                } catch (RuntimeException e) {
                    TeaMod.LOG.debug("ae craft: skipped a plan entry that could not be rendered", e);
                }
            }
            Collections.sort(out, PLAN_ORDER);
        } catch (RuntimeException e) {
            TeaMod.LOG.warn("ae craft: failed to populate the crafting plan", e);
        }
        return out;
    }

    private static final Comparator<ResourceStack> PLAN_ORDER = new Comparator<ResourceStack>() {

        @Override
        public int compare(ResourceStack a, ResourceStack b) {
            int cmp = Integer.compare(a.isItem() ? 0 : 1, b.isItem() ? 0 : 1);
            if (cmp != 0) return cmp;
            cmp = a.item.compareTo(b.item);
            if (cmp != 0) return cmp;
            cmp = a.fluid.compareTo(b.fluid);
            if (cmp != 0) return cmp;
            cmp = Integer.compare(a.meta, b.meta);
            if (cmp != 0) return cmp;
            cmp = a.nbtDigest.compareTo(b.nbtDigest);
            if (cmp != 0) return cmp;
            cmp = Long.compare(a.count, b.count);
            if (cmp != 0) return cmp;
            return a.display.compareTo(b.display);
        }
    };

    // ---------------------------------------------------------------------
    // Grid / CPU helpers
    // ---------------------------------------------------------------------

    private static World worldOf(IGrid grid) {
        try {
            IGridNode pivot = grid.getPivot();
            if (pivot != null) {
                World world = pivot.getWorld();
                if (world != null) return world;
            }
        } catch (RuntimeException e) {
            TeaMod.LOG.debug("ae craft: failed to read AE grid pivot world", e);
        }
        try {
            for (IGridNode node : grid.getNodes()) {
                if (node == null) continue;
                World world = node.getWorld();
                if (world != null) return world;
            }
        } catch (RuntimeException e) {
            TeaMod.LOG.debug("ae craft: failed to scan AE grid node worlds", e);
        }
        return null;
    }

    private static IGridNode actionableNode(IGrid grid) {
        try {
            IGridNode pivot = grid.getPivot();
            if (pivot != null) return pivot;
        } catch (RuntimeException e) {
            TeaMod.LOG.debug("ae craft: failed to read AE grid pivot node", e);
        }
        try {
            for (IGridNode node : grid.getNodes()) {
                if (node != null) return node;
            }
        } catch (RuntimeException e) {
            TeaMod.LOG.debug("ae craft: failed to scan AE grid nodes", e);
        }
        return null;
    }

    private static ICraftingCPU findCpuByLink(ICraftingGrid craftingGrid, String jobId) {
        for (ICraftingCPU cpu : craftingGrid.getCpus()) {
            if (!(cpu instanceof CraftingCPUCluster)) continue;
            try {
                ICraftingLink last = ((CraftingCPUCluster) cpu).getLastCraftingLink();
                if (last != null && jobId.equals(last.getCraftingID())) return cpu;
            } catch (RuntimeException e) {
                TeaMod.LOG.debug("ae craft: failed to inspect crafting CPU link", e);
            }
        }
        return null;
    }

    private static String cpuId(ICraftingCPU cpu) {
        if (cpu instanceof CraftingCPUCluster) {
            String id = clusterCpuId((CraftingCPUCluster) cpu);
            if (id != null) return id;
        }
        String name = "";
        int co = 0;
        long available = 0L;
        try {
            String n = cpu.getName();
            if (n != null) name = n;
        } catch (RuntimeException e) {
            CRAFT_WARN.warn("ae craft: failed to read crafting CPU name", e);
        }
        try {
            co = cpu.getCoProcessors();
        } catch (RuntimeException e) {
            CRAFT_WARN.warn("ae craft: failed to read crafting CPU co-processors", e);
        }
        try {
            available = cpu.getAvailableStorage();
        } catch (RuntimeException e) {
            CRAFT_WARN.warn("ae craft: failed to read crafting CPU available storage", e);
        }
        return CraftCpuIds.cpuHandle(0, name.hashCode(), co, (int) available, 0, 0, 0);
    }

    private static String clusterCpuId(CraftingCPUCluster cluster) {
        int dim = 0;
        int minX = 0;
        int minY = 0;
        int minZ = 0;
        int maxX = 0;
        int maxY = 0;
        int maxZ = 0;
        boolean any = false;
        try {
            Iterator<IGridHost> tiles = cluster.getTiles();
            if (tiles == null) return null;
            while (tiles.hasNext()) {
                IGridHost host = tiles.next();
                if (!(host instanceof TileCraftingTile)) continue;
                DimensionalCoord loc;
                try {
                    loc = ((TileCraftingTile) host).getLocation();
                } catch (RuntimeException e) {
                    continue;
                }
                if (loc == null) continue;
                if (!any) {
                    dim = loc.getDimension();
                    minX = maxX = loc.x;
                    minY = maxY = loc.y;
                    minZ = maxZ = loc.z;
                    any = true;
                } else {
                    if (loc.x < minX) minX = loc.x;
                    if (loc.y < minY) minY = loc.y;
                    if (loc.z < minZ) minZ = loc.z;
                    if (loc.x > maxX) maxX = loc.x;
                    if (loc.y > maxY) maxY = loc.y;
                    if (loc.z > maxZ) maxZ = loc.z;
                }
            }
        } catch (RuntimeException e) {
            return null;
        }
        if (!any) return null;
        return CraftCpuIds.cpuHandle(dim, minX, minY, minZ, maxX, maxY, maxZ);
    }

    private static CraftCpuInfo describeCpu(ICraftingCPU cpu, ItemLookup lookup) {
        String id = cpuId(cpu);
        String name = "";
        try {
            String n = cpu.getName();
            if (n != null) name = n;
        } catch (RuntimeException e) {
            CRAFT_WARN.warn("ae craft: failed to read crafting CPU name", e);
            name = "";
        }
        boolean busy = false;
        try {
            busy = cpu.isBusy();
        } catch (RuntimeException e) {
            CRAFT_WARN.warn("ae craft: failed to read crafting CPU busy state", e);
            busy = false;
        }
        int coProcessors = 0;
        try {
            coProcessors = cpu.getCoProcessors();
        } catch (RuntimeException e) {
            CRAFT_WARN.warn("ae craft: failed to read crafting CPU co-processors", e);
            coProcessors = 0;
        }
        long availableBytes = 0L;
        try {
            availableBytes = cpu.getAvailableStorage();
        } catch (RuntimeException e) {
            CRAFT_WARN.warn("ae craft: failed to read crafting CPU available storage", e);
            availableBytes = 0L;
        }
        Long usedBytes = null;
        try {
            usedBytes = Long.valueOf(cpu.getUsedStorage());
        } catch (RuntimeException e) {
            CRAFT_WARN.warn("ae craft: failed to read crafting CPU used storage", e);
            usedBytes = null;
        }
        Long startCount = null;
        try {
            startCount = Long.valueOf(cpu.getStartItemCount());
        } catch (RuntimeException e) {
            CRAFT_WARN.warn("ae craft: failed to read crafting CPU start item count", e);
            startCount = null;
        }
        Long remainingCount = null;
        try {
            remainingCount = Long.valueOf(cpu.getRemainingItemCount());
        } catch (RuntimeException e) {
            CRAFT_WARN.warn("ae craft: failed to read crafting CPU remaining item count", e);
            remainingCount = null;
        }
        Long elapsedTicks = null;
        try {
            elapsedTicks = Long.valueOf(cpu.getElapsedTime());
        } catch (RuntimeException e) {
            CRAFT_WARN.warn("ae craft: failed to read crafting CPU elapsed time", e);
            elapsedTicks = null;
        }
        ResourceStack finalOutput = null;
        try {
            IAEStack<?> out = cpu.getFinalMultiOutput();
            if (out != null) finalOutput = AeResourceJson.toResourceStack(out, false, lookup);
        } catch (RuntimeException e) {
            CRAFT_WARN.warn("ae craft: failed to read crafting CPU final output", e);
            finalOutput = null;
        }
        String craftingAllow = null;
        try {
            CraftingAllow mode = cpu.getCraftingAllowMode();
            if (mode != null) craftingAllow = mode.name();
        } catch (RuntimeException e) {
            CRAFT_WARN.warn("ae craft: failed to read crafting CPU crafting mode", e);
            craftingAllow = null;
        }
        return new CraftCpuInfo(
            id,
            name,
            busy,
            coProcessors,
            availableBytes,
            usedBytes,
            startCount,
            remainingCount,
            finalOutput,
            elapsedTicks,
            craftingAllow);
    }

    private static String messageOf(Throwable t) {
        if (t == null) return "unknown error";
        String message = t.getMessage();
        return message == null || message.isEmpty() ? t.getClass()
            .getName() : message;
    }

    // ---------------------------------------------------------------------
    // Requester / link handle
    // ---------------------------------------------------------------------

    private static final class CraftingRequester implements ICraftingRequester {

        private final IGridNode actionableNode;
        private final CraftJobListener listener;
        private final Set<ICraftingLink> activeLinks = new LinkedHashSet<ICraftingLink>();

        CraftingRequester(IGridNode actionableNode, CraftJobListener listener) {
            this.actionableNode = actionableNode;
            this.listener = listener;
        }

        void bind(ICraftingLink link) {
            if (link != null) activeLinks.add(link);
        }

        @Override
        public IGridNode getActionableNode() {
            return actionableNode;
        }

        @Override
        public IGridNode getGridNode(ForgeDirection dir) {
            return actionableNode;
        }

        @Override
        public AECableType getCableConnectionType(ForgeDirection dir) {
            return AECableType.NONE;
        }

        @Override
        public void securityBreak() {
            // System action requester: no security state to break.
        }

        @Override
        public ImmutableSet<ICraftingLink> getRequestedJobs() {
            return ImmutableSet.copyOf(activeLinks);
        }

        @Override
        public IAEStack<?> injectCraftedItems(ICraftingLink link, IAEStack<?> items, Actionable mode) {
            // The CPU invokes this from inside CraftingGridCache.injectItems, which is itself driven by
            // NetworkInventoryHandler. Returning the stack unchanged (the standalone-link behavior) tells the CPU
            // to report it as leftover to that outer handler, which then stores it into network storage (cells,
            // storage buses, ...). Injecting into the grid's storage monitor here would recursively re-enter
            // CraftingGridCache/CPU with the same output stack and lose or misroute it.
            return items;
        }

        @Override
        public void jobStateChange(ICraftingLink link) {
            if (link != null) activeLinks.remove(link);
            if (listener == null) return;
            try {
                listener.onStateChange();
            } catch (RuntimeException e) {
                TeaMod.LOG.warn("ae craft: job state listener failed", e);
            }
        }
    }

    private static final class Ae2JobHandle implements CraftJobHandle {

        private final ICraftingLink link;
        private final ICraftingCPU cpu;
        private final ItemLookup lookup;

        Ae2JobHandle(ICraftingLink link, ICraftingCPU cpu, ItemLookup lookup) {
            this.link = link;
            this.cpu = cpu;
            this.lookup = lookup;
        }

        @Override
        public void cancel() {
            try {
                link.cancel();
            } catch (RuntimeException e) {
                TeaMod.LOG.warn("ae craft: failed to cancel a crafting link", e);
            }
        }

        @Override
        public boolean isCancelled() {
            try {
                return link.isCanceled();
            } catch (RuntimeException e) {
                return false;
            }
        }

        @Override
        public boolean isDone() {
            try {
                return link.isDone();
            } catch (RuntimeException e) {
                return false;
            }
        }

        @Override
        public CraftProgress progress() {
            if (cpu == null) return null;
            try {
                Long used = Long.valueOf(cpu.getUsedStorage());
                Long start = Long.valueOf(cpu.getStartItemCount());
                Long remaining = Long.valueOf(cpu.getRemainingItemCount());
                ResourceStack finalOutput = null;
                IAEStack<?> out = cpu.getFinalMultiOutput();
                if (out != null) finalOutput = AeResourceJson.toResourceStack(out, false, lookup);
                return new CraftProgress(used, start, remaining, finalOutput);
            } catch (RuntimeException e) {
                return null;
            }
        }
    }
}
