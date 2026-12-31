package com.koracan.tea.mc;

import java.util.List;
import java.util.function.Function;

import net.minecraftforge.common.util.ForgeDirection;
import net.minecraftforge.fluids.Fluid;
import net.minecraftforge.fluids.FluidRegistry;
import net.minecraftforge.fluids.FluidStack;
import net.minecraftforge.fluids.FluidTankInfo;
import net.minecraftforge.fluids.IFluidHandler;
import net.minecraftforge.fluids.IFluidTank;

import com.koracan.tea.TeaMod;
import com.koracan.tea.ThrottledLog;
import com.koracan.tea.model.FluidPortAccess;
import com.koracan.tea.model.FluidStackData;
import com.koracan.tea.model.Roles;

/**
 * Forge/GT fluid port adapters. Handlers are always accessed through simulate=true before applying, and every
 * conversion/query is guarded so a broken modded handler or hatch cannot crash listing/inspection.
 *
 * <p>
 * Multi-tank handlers are exposed as a single aggregate port per handler: capacity is the sum of tank capacities and
 * the reported fluid is the first non-empty tank (amounts of that same fluid in other tanks are summed). This is a
 * documented limitation of the one-port-per-handler model; fill/drain still go through the real handler.
 */
final class McFluidPorts {

    private static final ThrottledLog FLUID_WARN = new ThrottledLog();

    private McFluidPorts() {}

    // ---------------------------------------------------------------------
    // Conversion helpers
    // ---------------------------------------------------------------------

    static FluidStackData toData(FluidStack stack) {
        if (stack == null || stack.amount <= 0) return null;
        Fluid fluid;
        try {
            fluid = stack.getFluid();
        } catch (RuntimeException ex) {
            return null;
        }
        if (fluid == null) return null;
        String name;
        try {
            name = fluid.getName();
        } catch (RuntimeException ex) {
            return null;
        }
        if (name == null || name.isEmpty()) return null;
        String display = "";
        try {
            String localized = stack.getLocalizedName();
            if (localized != null) display = localized;
        } catch (RuntimeException | LinkageError e) {
            TeaMod.LOG.debug("fluid port: failed to read localized fluid name " + name, e);
        }
        return new FluidStackData(name, stack.amount, display);
    }

    static FluidStack toStack(FluidStackData data) {
        if (data == null || data.amount <= 0 || data.fluid == null || data.fluid.isEmpty()) return null;
        Fluid fluid;
        try {
            fluid = FluidRegistry.getFluid(data.fluid);
        } catch (RuntimeException | LinkageError ex) {
            return null;
        }
        if (fluid == null) return null;
        return new FluidStack(fluid, data.amount);
    }

    private static Fluid safeFluidByName(String name) {
        try {
            return FluidRegistry.getFluid(name);
        } catch (RuntimeException | LinkageError ex) {
            return null;
        }
    }

    // ---------------------------------------------------------------------
    // Generic tile entry points
    // ---------------------------------------------------------------------

    static boolean isFluidTile(Object tile) {
        return tile instanceof IFluidHandler || tile instanceof IFluidTank;
    }

    /** Builds the fluid ports of a non-GT tile (IInventory or fluid-only). Never returns null. */
    static void appendTilePorts(List<FluidPortAccess> out, String owner, String label, Object tile) {
        if (tile == null) return;
        try {
            if (tile instanceof IFluidHandler) {
                IFluidHandler handler = (IFluidHandler) tile;
                ForgeDirection dir = resolveDirection(handler);
                out.add(
                    handlerPort(
                        owner,
                        out.size(),
                        Roles.STORAGE,
                        label,
                        handler,
                        null,
                        null,
                        dir,
                        false,
                        McFluidPorts::toStack));
            } else if (tile instanceof IFluidTank) {
                IFluidTank tank = (IFluidTank) tile;
                out.add(tankPort(owner, out.size(), Roles.STORAGE, label, tank, null, null, McFluidPorts::toStack));
            }
        } catch (RuntimeException e) {
            TeaMod.LOG.debug("fluid port: failed to build fluid ports for " + owner, e);
        }
    }

    // ---------------------------------------------------------------------
    // Factory methods (also used by unit tests)
    // ---------------------------------------------------------------------

    static FluidPortAccess handlerPort(String owner, int index, String role, String label, IFluidHandler handler,
        Boolean canInsert, Boolean canExtract, ForgeDirection direction, boolean tankDirect,
        Function<FluidStackData, FluidStack> toStack) {
        boolean insert = canInsert != null ? canInsert.booleanValue() : defaultCanFill(handler, direction);
        boolean extract = canExtract != null ? canExtract.booleanValue() : defaultCanDrain(handler, direction);
        return new HandlerPort(owner, index, role, label, handler, direction, tankDirect, insert, extract, toStack);
    }

    static FluidPortAccess tankPort(String owner, int index, String role, String label, IFluidTank tank,
        Boolean canInsert, Boolean canExtract, Function<FluidStackData, FluidStack> toStack) {
        boolean insert = canInsert != null ? canInsert.booleanValue() : defaultTankCapacity(tank) > 0;
        boolean extract = canExtract != null ? canExtract.booleanValue() : defaultTankCapacity(tank) > 0;
        return new TankPort(owner, index, role, label, tank, insert, extract, toStack);
    }

    // ---------------------------------------------------------------------
    // Direction / capability probes
    // ---------------------------------------------------------------------

    static ForgeDirection resolveDirection(IFluidHandler handler) {
        ForgeDirection[] candidates = { ForgeDirection.UNKNOWN, ForgeDirection.DOWN, ForgeDirection.UP,
            ForgeDirection.NORTH, ForgeDirection.SOUTH, ForgeDirection.WEST, ForgeDirection.EAST };
        ForgeDirection fallback = ForgeDirection.UNKNOWN;
        boolean fallbackHasTank = false;
        for (ForgeDirection dir : candidates) {
            FluidTankInfo[] infos;
            try {
                infos = handler.getTankInfo(dir);
            } catch (RuntimeException ex) {
                continue;
            }
            if (infos == null) continue;
            if (infos.length > 0) {
                fallback = dir;
                boolean hasCapacity = false;
                for (FluidTankInfo info : infos) {
                    if (info != null && (info.capacity > 0 || info.fluid != null)) hasCapacity = true;
                }
                if (hasCapacity) return dir;
                if (!fallbackHasTank) {
                    fallbackHasTank = true;
                    fallback = dir;
                }
            }
        }
        return fallback;
    }

    private static int defaultTankCapacity(IFluidTank tank) {
        try {
            return Math.max(0, tank.getCapacity());
        } catch (RuntimeException ex) {
            return 0;
        }
    }

    private static boolean defaultCanFill(IFluidHandler handler, ForgeDirection dir) {
        Fluid probe = probeFluid(handler, dir);
        if (probe != null) {
            try {
                if (handler.canFill(dir, probe)) return true;
            } catch (RuntimeException e) {
                FLUID_WARN.warn("fluid port: canFill probe failed", e);
            }
        }
        Fluid fallback = safeFluidByName("water");
        if (fallback != null && !fallback.equals(probe)) {
            try {
                if (handler.canFill(dir, fallback)) return true;
            } catch (RuntimeException e) {
                FLUID_WARN.warn("fluid port: canFill water probe failed", e);
            }
        }
        fallback = safeFluidByName("lava");
        if (fallback != null && !fallback.equals(probe)) {
            try {
                if (handler.canFill(dir, fallback)) return true;
            } catch (RuntimeException e) {
                FLUID_WARN.warn("fluid port: canFill lava probe failed", e);
            }
        }
        if (probe == null && safeFluidByName("water") == null && safeFluidByName("lava") == null) {
            return handlerCapacity(handler, dir, false) > 0;
        }
        return false;
    }

    private static boolean defaultCanDrain(IFluidHandler handler, ForgeDirection dir) {
        Fluid probe = probeFluid(handler, dir);
        if (probe != null) {
            try {
                if (handler.canDrain(dir, probe)) return true;
            } catch (RuntimeException e) {
                FLUID_WARN.warn("fluid port: canDrain probe failed", e);
            }
        }
        Fluid fallback = safeFluidByName("water");
        if (fallback != null && !fallback.equals(probe)) {
            try {
                if (handler.canDrain(dir, fallback)) return true;
            } catch (RuntimeException e) {
                FLUID_WARN.warn("fluid port: canDrain water probe failed", e);
            }
        }
        fallback = safeFluidByName("lava");
        if (fallback != null && !fallback.equals(probe)) {
            try {
                if (handler.canDrain(dir, fallback)) return true;
            } catch (RuntimeException e) {
                FLUID_WARN.warn("fluid port: canDrain lava probe failed", e);
            }
        }
        if (probe == null && safeFluidByName("water") == null && safeFluidByName("lava") == null) {
            return handlerCapacity(handler, dir, false) > 0;
        }
        return false;
    }

    private static Fluid probeFluid(IFluidHandler handler, ForgeDirection dir) {
        FluidStack first = firstFluid(handler, dir, false);
        if (first != null) {
            try {
                return first.getFluid();
            } catch (RuntimeException e) {
                TeaMod.LOG.debug("fluid port: failed to read probe fluid", e);
            }
        }
        return null;
    }

    private static FluidStack firstFluid(IFluidHandler handler, ForgeDirection dir, boolean directTank) {
        if (directTank && handler instanceof IFluidTank) {
            try {
                return ((IFluidTank) handler).getFluid();
            } catch (RuntimeException ex) {
                return null;
            }
        }
        FluidTankInfo[] infos = null;
        try {
            infos = handler.getTankInfo(dir);
        } catch (RuntimeException e) {
            FLUID_WARN.warn("fluid port: failed to read fluid tank info", e);
            infos = null;
        }
        if (infos != null) {
            for (FluidTankInfo info : infos) {
                if (info == null) continue;
                if (info.fluid != null && info.fluid.getFluid() != null && info.fluid.amount > 0) {
                    return info.fluid;
                }
            }
        }
        if (handler instanceof IFluidTank) {
            try {
                return ((IFluidTank) handler).getFluid();
            } catch (RuntimeException e) {
                TeaMod.LOG.debug("fluid port: failed to read tank fluid", e);
            }
        }
        return null;
    }

    static int handlerCapacity(IFluidHandler handler, ForgeDirection dir, boolean directTank) {
        if (directTank && handler instanceof IFluidTank) {
            try {
                return Math.max(0, ((IFluidTank) handler).getCapacity());
            } catch (RuntimeException ex) {
                return 0;
            }
        }
        FluidTankInfo[] infos = null;
        try {
            infos = handler.getTankInfo(dir);
        } catch (RuntimeException e) {
            FLUID_WARN.warn("fluid port: failed to read fluid tank info for capacity", e);
            infos = null;
        }
        if (infos != null && infos.length > 0) {
            long total = 0L;
            boolean saw = false;
            for (FluidTankInfo info : infos) {
                if (info == null) continue;
                saw = true;
                if (info.capacity > 0) total += info.capacity;
                if (total >= Integer.MAX_VALUE) return Integer.MAX_VALUE;
            }
            if (saw) return (int) total;
        }
        if (handler instanceof IFluidTank) {
            try {
                return Math.max(0, ((IFluidTank) handler).getCapacity());
            } catch (RuntimeException e) {
                TeaMod.LOG.debug("fluid port: failed to read direct tank capacity", e);
            }
        }
        return 0;
    }

    private static FluidStackData readHandlerFluid(IFluidHandler handler, ForgeDirection dir, boolean directTank) {
        if (directTank && handler instanceof IFluidTank) {
            try {
                return toData(((IFluidTank) handler).getFluid());
            } catch (RuntimeException ex) {
                return null;
            }
        }
        FluidTankInfo[] infos = null;
        try {
            infos = handler.getTankInfo(dir);
        } catch (RuntimeException e) {
            FLUID_WARN.warn("fluid port: failed to read fluid tank info for contents", e);
            infos = null;
        }
        if (infos != null && infos.length > 0) {
            FluidStack first = null;
            for (FluidTankInfo info : infos) {
                if (info == null) continue;
                if (info.fluid != null && info.fluid.getFluid() != null && info.fluid.amount > 0) {
                    first = info.fluid;
                    break;
                }
            }
            if (first != null) {
                FluidStackData data = toData(first);
                if (data == null) return null;
                long total = 0L;
                for (FluidTankInfo info : infos) {
                    if (info == null || info.fluid == null || info.fluid.getFluid() == null) continue;
                    if (first.getFluid()
                        .getName()
                        .equals(
                            info.fluid.getFluid()
                                .getName())) {
                        if (info.fluid.amount > 0) total += info.fluid.amount;
                    }
                }
                int amount = (int) Math.min(Integer.MAX_VALUE, Math.max(data.amount, total));
                return data.withAmount(amount);
            }
            return null;
        }
        if (handler instanceof IFluidTank) {
            try {
                return toData(((IFluidTank) handler).getFluid());
            } catch (RuntimeException e) {
                TeaMod.LOG.debug("fluid port: failed to read direct tank fluid", e);
            }
        }
        return null;
    }

    // ---------------------------------------------------------------------
    // Port implementations
    // ---------------------------------------------------------------------

    abstract static class BasePort implements FluidPortAccess {

        private final String ownerHandle;
        private final int index;
        private final String role;
        private final String label;

        BasePort(String ownerHandle, int index, String role, String label) {
            this.ownerHandle = ownerHandle == null ? "" : ownerHandle;
            this.index = index;
            this.role = role == null ? "" : role;
            this.label = label == null ? "" : label;
        }

        @Override
        public String ownerHandle() {
            return ownerHandle;
        }

        @Override
        public int index() {
            return index;
        }

        @Override
        public String role() {
            return role;
        }

        @Override
        public String label() {
            return label;
        }

        protected abstract FluidStackData read();

        protected abstract int rawCapacity();

        protected abstract boolean insertAllowed();

        protected abstract boolean extractAllowed();

        protected abstract int rawFill(FluidStackData fluid, boolean simulate);

        protected abstract FluidStackData rawDrain(int maxAmount, boolean simulate);

        @Override
        public int capacity() {
            try {
                return Math.max(0, rawCapacity());
            } catch (RuntimeException ex) {
                return 0;
            }
        }

        @Override
        public boolean canInsert() {
            try {
                return insertAllowed();
            } catch (RuntimeException ex) {
                return false;
            }
        }

        @Override
        public boolean canExtract() {
            try {
                return extractAllowed();
            } catch (RuntimeException ex) {
                return false;
            }
        }

        @Override
        public FluidStackData get() {
            try {
                FluidStackData data = read();
                if (data == null || data.amount <= 0) return null;
                if (data.fluid == null || data.fluid.isEmpty()) return null;
                return data;
            } catch (RuntimeException ex) {
                return null;
            }
        }

        @Override
        public int fill(FluidStackData fluid, boolean simulate) {
            if (fluid == null || fluid.amount <= 0) return 0;
            if (fluid.fluid == null || fluid.fluid.isEmpty()) return 0;
            if (!canInsert()) return 0;
            FluidStackData current = get();
            if (current != null && !current.sameFluid(fluid)) return 0;
            int cap = capacity();
            if (cap <= 0) return 0;
            int used = current == null ? 0 : Math.max(0, current.amount);
            int space = cap - used;
            if (space <= 0) return 0;
            int amount = Math.min(fluid.amount, space);
            if (amount <= 0) return 0;
            int accepted;
            try {
                accepted = rawFill(fluid.withAmount(amount), simulate);
            } catch (RuntimeException ex) {
                return 0;
            }
            return Math.max(0, Math.min(accepted, amount));
        }

        @Override
        public FluidStackData drain(int maxAmount, boolean simulate) {
            if (maxAmount <= 0) return null;
            if (!canExtract()) return null;
            FluidStackData current = get();
            if (current == null || current.amount <= 0) return null;
            int amount = Math.min(maxAmount, current.amount);
            if (amount <= 0) return null;
            FluidStackData result;
            try {
                result = rawDrain(amount, simulate);
            } catch (RuntimeException ex) {
                return null;
            }
            if (result == null || result.amount <= 0) return null;
            if (result.fluid == null || result.fluid.isEmpty()) return null;
            return result.amount > amount ? result.withAmount(amount) : result;
        }
    }

    private static final class HandlerPort extends BasePort {

        private final IFluidHandler handler;
        private final ForgeDirection direction;
        private final boolean tankDirect;
        private final boolean canInsert;
        private final boolean canExtract;
        private final Function<FluidStackData, FluidStack> toStack;

        HandlerPort(String owner, int index, String role, String label, IFluidHandler handler, ForgeDirection direction,
            boolean tankDirect, boolean canInsert, boolean canExtract, Function<FluidStackData, FluidStack> toStack) {
            super(owner, index, role, label);
            this.handler = handler;
            this.direction = direction == null ? ForgeDirection.UNKNOWN : direction;
            this.tankDirect = tankDirect;
            this.canInsert = canInsert;
            this.canExtract = canExtract;
            this.toStack = toStack == null ? McFluidPorts::toStack : toStack;
        }

        @Override
        protected FluidStackData read() {
            return readHandlerFluid(handler, direction, tankDirect);
        }

        @Override
        protected int rawCapacity() {
            return handlerCapacity(handler, direction, tankDirect);
        }

        @Override
        protected boolean insertAllowed() {
            return canInsert;
        }

        @Override
        protected boolean extractAllowed() {
            return canExtract;
        }

        @Override
        protected int rawFill(FluidStackData fluid, boolean simulate) {
            FluidStack stack = toStack.apply(fluid);
            if (stack == null) return 0;
            return handler.fill(direction, stack, !simulate);
        }

        @Override
        protected FluidStackData rawDrain(int maxAmount, boolean simulate) {
            return toData(handler.drain(direction, maxAmount, !simulate));
        }
    }

    private static final class TankPort extends BasePort {

        private final IFluidTank tank;
        private final boolean canInsert;
        private final boolean canExtract;
        private final Function<FluidStackData, FluidStack> toStack;

        TankPort(String owner, int index, String role, String label, IFluidTank tank, boolean canInsert,
            boolean canExtract, Function<FluidStackData, FluidStack> toStack) {
            super(owner, index, role, label);
            this.tank = tank;
            this.canInsert = canInsert;
            this.canExtract = canExtract;
            this.toStack = toStack == null ? McFluidPorts::toStack : toStack;
        }

        @Override
        protected FluidStackData read() {
            return toData(tank.getFluid());
        }

        @Override
        protected int rawCapacity() {
            return tank.getCapacity();
        }

        @Override
        protected boolean insertAllowed() {
            return canInsert;
        }

        @Override
        protected boolean extractAllowed() {
            return canExtract;
        }

        @Override
        protected int rawFill(FluidStackData fluid, boolean simulate) {
            FluidStack stack = toStack.apply(fluid);
            if (stack == null) return 0;
            return tank.fill(stack, !simulate);
        }

        @Override
        protected FluidStackData rawDrain(int maxAmount, boolean simulate) {
            return toData(tank.drain(maxAmount, !simulate));
        }
    }

}
