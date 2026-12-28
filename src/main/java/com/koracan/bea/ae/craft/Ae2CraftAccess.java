package com.koracan.bea.ae.craft;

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
import com.google.gson.JsonObject;
import com.koracan.bea.BeaMod;
import com.koracan.bea.ae.AeNetworkIndex;
import com.koracan.bea.ae.AeResourceJson;
import com.koracan.bea.ae.AeSystem;
import com.koracan.bea.model.BeaException;
import com.koracan.bea.model.ErrorCodes;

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
import appeng.api.networking.storage.IStorageGrid;
import appeng.api.storage.IMEMonitor;
import appeng.api.storage.data.IAEStack;
import appeng.api.storage.data.IAEStackType;
import appeng.api.storage.data.IItemList;
import appeng.api.util.AECableType;
import appeng.api.util.DimensionalCoord;
import appeng.me.cluster.implementations.CraftingCPUCluster;
import appeng.tile.crafting.TileCraftingTile;

/**
 * AE2 adapter for crafting: starts tick-scheduled CraftingJobV2 simulations, submits jobs through a non-null
 * {@link ICraftingRequester} that injects outputs back into the same network storage, and derives CPU handles.
 */
public final class Ae2CraftAccess implements AeCraftAccess {

    private final AeNetworkIndex index;

    public Ae2CraftAccess(AeNetworkIndex index) {
        if (index == null) throw new IllegalArgumentException("index must not be null");
        this.index = index;
    }

    @Override
    public void beginSimulation(String networkHandle, CraftTarget target, final CraftSimulationCallback callback) {
        if (target == null) throw new IllegalArgumentException("target must not be null");
        if (callback == null) throw new IllegalArgumentException("callback must not be null");
        IGrid grid = index.resolveGrid(networkHandle);
        final ICraftingGrid craftingGrid = grid.getCache(ICraftingGrid.class);
        if (craftingGrid == null) {
            throw new BeaException(ErrorCodes.UNSUPPORTED, "AE network has no crafting grid: " + networkHandle);
        }
        World world = worldOf(grid);
        if (world == null) {
            throw new BeaException(ErrorCodes.BAD_STATE, "AE network has no loaded world for crafting");
        }
        if (!(target.payload instanceof IAEStack)) {
            throw new BeaException(ErrorCodes.INTERNAL, "Craft target is not an AE stack");
        }
        IAEStack<?> stack = (IAEStack<?>) target.payload;
        craftingGrid.beginCraftingJob(world, grid, AeSystem.source(), stack, new ICraftingCallback() {

            @Override
            public void calculationComplete(ICraftingJob job) {
                CraftPlanResult result;
                try {
                    result = classify(job);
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
            throw new BeaException(ErrorCodes.UNSUPPORTED, "AE network has no crafting grid: " + networkHandle);
        }
        if (!(simulation.job instanceof ICraftingJob)) {
            throw new BeaException(ErrorCodes.BAD_STATE, "Craft simulation is missing its AE job");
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
                throw new BeaException(ErrorCodes.UNKNOWN_HANDLE, "Unknown crafting CPU handle: " + cpuHandle);
            }
        }
        IGridNode actionable = actionableNode(grid);
        if (actionable == null) {
            throw new BeaException(ErrorCodes.BAD_STATE, "AE network has no actionable node for crafting");
        }
        CraftingRequester requester = new CraftingRequester(grid, actionable, listener);
        ICraftingLink link;
        try {
            link = craftingGrid.submitJob(job, requester, target, false, AeSystem.source(), false);
        } catch (RuntimeException e) {
            throw new BeaException(ErrorCodes.INTERNAL, "Crafting job submission failed: " + messageOf(e), e);
        }
        if (link == null) {
            throw new BeaException(ErrorCodes.BAD_STATE, "No eligible crafting CPU accepted the job");
        }
        String jobId = link.getCraftingID();
        if (jobId == null || jobId.isEmpty()) {
            try {
                link.cancel();
            } catch (RuntimeException ignored) {
                // best effort
            }
            throw new BeaException(ErrorCodes.INTERNAL, "Crafting link has no crafting id");
        }
        requester.bind(link);
        ICraftingCPU chosen = target;
        if (chosen == null) chosen = findCpuByLink(craftingGrid, jobId);
        if (chosen == null) {
            try {
                link.cancel();
            } catch (RuntimeException ignored) {
                // best effort
            }
            throw new BeaException(ErrorCodes.INTERNAL, "Could not identify the crafting CPU that accepted the job");
        }
        CraftCpuInfo cpuInfo = describeCpu(chosen);
        return new CraftSubmission(jobId, cpuInfo, new Ae2JobHandle(link, chosen));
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
                CraftCpuInfo info = describeCpu(cpu);
                if (info != null) out.add(info);
            } catch (RuntimeException e) {
                BeaMod.LOG.warn("ae craft: failed to read a crafting CPU", e);
            }
        }
        return out;
    }

    // ---------------------------------------------------------------------
    // Simulation classification / plan
    // ---------------------------------------------------------------------

    @SuppressWarnings("rawtypes")
    private static CraftPlanResult classify(ICraftingJob job) {
        if (job == null) return CraftPlanResult.failure(null, "crafting calculation produced no job");
        boolean cancelled = false;
        if (job instanceof Future) {
            try {
                cancelled = ((Future<?>) job).isCancelled();
            } catch (RuntimeException ignored) {
                cancelled = false;
            }
        }
        boolean simulation = false;
        try {
            simulation = job.isSimulation();
        } catch (RuntimeException ignored) {
            simulation = false;
        }
        String errorMessage = "";
        try {
            String message = job.getErrorMessage();
            if (message != null) errorMessage = message.trim();
        } catch (RuntimeException ignored) {
            errorMessage = "";
        }
        long bytes = 0L;
        try {
            bytes = job.getByteTotal();
        } catch (RuntimeException ignored) {
            bytes = 0L;
        }
        List<JsonObject> plan = planOf(job);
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
    private static List<JsonObject> planOf(ICraftingJob job) {
        List<JsonObject> out = new ArrayList<JsonObject>();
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
                    JsonObject json = AeResourceJson.stackToJson(rendered, false);
                    if (json != null) out.add(json);
                } catch (RuntimeException e) {
                    BeaMod.LOG.debug("ae craft: skipped a plan entry that could not be rendered", e);
                }
            }
            Collections.sort(out, PLAN_ORDER);
        } catch (RuntimeException e) {
            BeaMod.LOG.warn("ae craft: failed to populate the crafting plan", e);
        }
        return out;
    }

    private static final Comparator<JsonObject> PLAN_ORDER = new Comparator<JsonObject>() {

        @Override
        public int compare(JsonObject a, JsonObject b) {
            int cmp = Integer.compare(kindRank(a), kindRank(b));
            if (cmp != 0) return cmp;
            cmp = stringField(a, "item").compareTo(stringField(b, "item"));
            if (cmp != 0) return cmp;
            cmp = stringField(a, "fluid").compareTo(stringField(b, "fluid"));
            if (cmp != 0) return cmp;
            cmp = Integer.compare(intField(a, "meta"), intField(b, "meta"));
            if (cmp != 0) return cmp;
            cmp = stringField(a, "nbtDigest").compareTo(stringField(b, "nbtDigest"));
            if (cmp != 0) return cmp;
            cmp = Long.compare(
                longField(a, "count") + longField(a, "amount"),
                longField(b, "count") + longField(b, "amount"));
            if (cmp != 0) return cmp;
            return stringField(a, "display").compareTo(stringField(b, "display"));
        }
    };

    private static int kindRank(JsonObject o) {
        return "item".equals(stringField(o, "kind")) ? 0 : 1;
    }

    private static String stringField(JsonObject o, String key) {
        if (o == null || !o.has(key)
            || !o.get(key)
                .isJsonPrimitive())
            return "";
        try {
            return o.get(key)
                .getAsString();
        } catch (RuntimeException e) {
            return "";
        }
    }

    private static int intField(JsonObject o, String key) {
        if (o == null || !o.has(key)
            || !o.get(key)
                .isJsonPrimitive())
            return 0;
        try {
            return o.get(key)
                .getAsInt();
        } catch (RuntimeException e) {
            return 0;
        }
    }

    private static long longField(JsonObject o, String key) {
        if (o == null || !o.has(key)
            || !o.get(key)
                .isJsonPrimitive())
            return 0L;
        try {
            return o.get(key)
                .getAsLong();
        } catch (RuntimeException e) {
            return 0L;
        }
    }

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
        } catch (RuntimeException ignored) {
            // fall through to node scan
        }
        try {
            for (IGridNode node : grid.getNodes()) {
                if (node == null) continue;
                World world = node.getWorld();
                if (world != null) return world;
            }
        } catch (RuntimeException ignored) {
            // no world available
        }
        return null;
    }

    private static IGridNode actionableNode(IGrid grid) {
        try {
            IGridNode pivot = grid.getPivot();
            if (pivot != null) return pivot;
        } catch (RuntimeException ignored) {
            // fall through
        }
        try {
            for (IGridNode node : grid.getNodes()) {
                if (node != null) return node;
            }
        } catch (RuntimeException ignored) {
            // no node available
        }
        return null;
    }

    private static ICraftingCPU findCpuByLink(ICraftingGrid craftingGrid, String jobId) {
        for (ICraftingCPU cpu : craftingGrid.getCpus()) {
            if (!(cpu instanceof CraftingCPUCluster)) continue;
            try {
                ICraftingLink last = ((CraftingCPUCluster) cpu).getLastCraftingLink();
                if (last != null && jobId.equals(last.getCraftingID())) return cpu;
            } catch (RuntimeException ignored) {
                // try next cpu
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
        } catch (RuntimeException ignored) {
            // optional fallback input
        }
        try {
            co = cpu.getCoProcessors();
        } catch (RuntimeException ignored) {
            // optional fallback input
        }
        try {
            available = cpu.getAvailableStorage();
        } catch (RuntimeException ignored) {
            // optional fallback input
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

    private static CraftCpuInfo describeCpu(ICraftingCPU cpu) {
        String id = cpuId(cpu);
        String name = "";
        try {
            String n = cpu.getName();
            if (n != null) name = n;
        } catch (RuntimeException ignored) {
            name = "";
        }
        boolean busy = false;
        try {
            busy = cpu.isBusy();
        } catch (RuntimeException ignored) {
            busy = false;
        }
        int coProcessors = 0;
        try {
            coProcessors = cpu.getCoProcessors();
        } catch (RuntimeException ignored) {
            coProcessors = 0;
        }
        long availableBytes = 0L;
        try {
            availableBytes = cpu.getAvailableStorage();
        } catch (RuntimeException ignored) {
            availableBytes = 0L;
        }
        Long usedBytes = null;
        try {
            usedBytes = Long.valueOf(cpu.getUsedStorage());
        } catch (RuntimeException ignored) {
            usedBytes = null;
        }
        Long startCount = null;
        try {
            startCount = Long.valueOf(cpu.getStartItemCount());
        } catch (RuntimeException ignored) {
            startCount = null;
        }
        Long remainingCount = null;
        try {
            remainingCount = Long.valueOf(cpu.getRemainingItemCount());
        } catch (RuntimeException ignored) {
            remainingCount = null;
        }
        Long elapsedTicks = null;
        try {
            elapsedTicks = Long.valueOf(cpu.getElapsedTime());
        } catch (RuntimeException ignored) {
            elapsedTicks = null;
        }
        JsonObject finalOutput = null;
        try {
            IAEStack<?> out = cpu.getFinalMultiOutput();
            if (out != null) finalOutput = AeResourceJson.stackToJson(out, false);
        } catch (RuntimeException ignored) {
            finalOutput = null;
        }
        String craftingAllow = null;
        try {
            CraftingAllow mode = cpu.getCraftingAllowMode();
            if (mode != null) craftingAllow = mode.name();
        } catch (RuntimeException ignored) {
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

        private final IGrid grid;
        private final IGridNode actionableNode;
        private final CraftJobListener listener;
        private final Set<ICraftingLink> activeLinks = new LinkedHashSet<ICraftingLink>();

        CraftingRequester(IGrid grid, IGridNode actionableNode, CraftJobListener listener) {
            this.grid = grid;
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
            if (items == null) return null;
            try {
                IStorageGrid storage = grid.getCache(IStorageGrid.class);
                if (storage == null) return items;
                IAEStackType<?> type = items.getStackType();
                if (type == null) return items;
                IMEMonitor<?> monitor = storage.getMEMonitor(type);
                if (monitor == null) return items;
                return inject(monitor, items, mode);
            } catch (RuntimeException e) {
                BeaMod.LOG.warn("ae craft: failed to inject crafted output into network storage", e);
                return items;
            }
        }

        @SuppressWarnings({ "rawtypes", "unchecked" })
        private static IAEStack<?> inject(IMEMonitor monitor, IAEStack<?> items, Actionable mode) {
            return (IAEStack<?>) monitor.injectItems(items, mode, AeSystem.source());
        }

        @Override
        public void jobStateChange(ICraftingLink link) {
            if (link != null) activeLinks.remove(link);
            if (listener == null) return;
            try {
                listener.onStateChange();
            } catch (RuntimeException e) {
                BeaMod.LOG.warn("ae craft: job state listener failed", e);
            }
        }
    }

    private static final class Ae2JobHandle implements CraftJobHandle {

        private final ICraftingLink link;
        private final ICraftingCPU cpu;

        Ae2JobHandle(ICraftingLink link, ICraftingCPU cpu) {
            this.link = link;
            this.cpu = cpu;
        }

        @Override
        public void cancel() {
            try {
                link.cancel();
            } catch (RuntimeException e) {
                BeaMod.LOG.warn("ae craft: failed to cancel a crafting link", e);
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
                JsonObject finalOutput = null;
                IAEStack<?> out = cpu.getFinalMultiOutput();
                if (out != null) finalOutput = AeResourceJson.stackToJson(out, false);
                return new CraftProgress(used, start, remaining, finalOutput);
            } catch (RuntimeException e) {
                return null;
            }
        }
    }
}
