package com.koracan.tea.mc;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;

import net.minecraftforge.common.util.ForgeDirection;
import net.minecraftforge.fluids.Fluid;
import net.minecraftforge.fluids.FluidStack;
import net.minecraftforge.fluids.FluidTankInfo;
import net.minecraftforge.fluids.IFluidHandler;
import net.minecraftforge.fluids.IFluidTank;

import org.junit.Test;

import com.koracan.tea.model.FluidPortAccess;
import com.koracan.tea.model.FluidStackData;
import com.koracan.tea.model.Roles;

import cpw.mods.fml.common.registry.RegistryDelegate;
import gregtech.api.interfaces.ITexture;
import gregtech.api.interfaces.metatileentity.IMetaTileEntity;
import gregtech.api.interfaces.tileentity.IGregTechTileEntity;
import gregtech.api.metatileentity.implementations.MTEBasicMachine;

public class McFluidPortsTest {

    private static final Fluid WATER = new Fluid("water");
    private static final Fluid LAVA = new Fluid("lava");
    private static final Function<FluidStackData, FluidStack> CONVERTER = data -> {
        if (data == null || data.amount <= 0) return null;
        if ("water".equals(data.fluid)) return FluidStacks.create(WATER, data.amount);
        if ("lava".equals(data.fluid)) return FluidStacks.create(LAVA, data.amount);
        return null;
    };

    /**
     * Builds FluidStack instances for unit tests without triggering Minecraft/FluidRegistry bootstrap, which requires
     * blocks to be registered. Production code always uses the normal FluidStack constructor via FluidRegistry.
     */
    private static final class FluidStacks {

        private static final sun.misc.Unsafe UNSAFE;
        private static final long FLUID_OFFSET;
        private static final long AMOUNT_OFFSET;
        private static final long DELEGATE_OFFSET;

        static {
            try {
                Field unsafeField = sun.misc.Unsafe.class.getDeclaredField("theUnsafe");
                unsafeField.setAccessible(true);
                UNSAFE = (sun.misc.Unsafe) unsafeField.get(null);
                FLUID_OFFSET = UNSAFE.objectFieldOffset(FluidStack.class.getDeclaredField("fluid"));
                AMOUNT_OFFSET = UNSAFE.objectFieldOffset(FluidStack.class.getDeclaredField("amount"));
                DELEGATE_OFFSET = UNSAFE.objectFieldOffset(FluidStack.class.getDeclaredField("fluidDelegate"));
            } catch (ReflectiveOperationException ex) {
                throw new RuntimeException(ex);
            }
        }

        static FluidStack create(final Fluid fluid, int amount) {
            try {
                FluidStack stack = (FluidStack) UNSAFE.allocateInstance(FluidStack.class);
                UNSAFE.putObject(stack, FLUID_OFFSET, fluid);
                UNSAFE.putInt(stack, AMOUNT_OFFSET, amount);
                RegistryDelegate<Fluid> delegate = new RegistryDelegate<Fluid>() {

                    @Override
                    public Fluid get() {
                        return fluid;
                    }

                    @Override
                    public String name() {
                        return fluid.getName();
                    }

                    @Override
                    public Class<Fluid> type() {
                        return Fluid.class;
                    }
                };
                UNSAFE.putObject(stack, DELEGATE_OFFSET, delegate);
                return stack;
            } catch (InstantiationException ex) {
                throw new RuntimeException(ex);
            }
        }

        static FluidStack copy(FluidStack source, int amount) {
            return create(source.getFluid(), amount);
        }
    }

    private static final class FakeTank implements IFluidTank {

        int capacity;
        FluidStack fluid;

        FakeTank(int capacity) {
            this.capacity = capacity;
        }

        FakeTank(FluidStack initial, int capacity) {
            this.fluid = initial;
            this.capacity = capacity;
        }

        @Override
        public FluidStack getFluid() {
            return fluid;
        }

        @Override
        public int getFluidAmount() {
            return fluid == null ? 0 : fluid.amount;
        }

        @Override
        public int getCapacity() {
            return capacity;
        }

        @Override
        public FluidTankInfo getInfo() {
            return new FluidTankInfo(fluid, capacity);
        }

        @Override
        public int fill(FluidStack resource, boolean doFill) {
            if (resource == null || resource.amount <= 0) return 0;
            if (fluid != null && fluid.getFluid() != resource.getFluid()) return 0;
            int used = fluid == null ? 0 : fluid.amount;
            int space = capacity - used;
            if (space <= 0) return 0;
            int accepted = Math.min(space, resource.amount);
            if (doFill && accepted > 0) {
                fluid = fluid == null ? FluidStacks.copy(resource, accepted)
                    : FluidStacks.create(fluid.getFluid(), used + accepted);
            }
            return accepted;
        }

        @Override
        public FluidStack drain(int maxDrain, boolean doDrain) {
            if (fluid == null || maxDrain <= 0) return null;
            int amount = Math.min(maxDrain, fluid.amount);
            if (amount <= 0) return null;
            FluidStack out = FluidStacks.create(fluid.getFluid(), amount);
            if (doDrain) {
                fluid = amount >= fluid.amount ? null : FluidStacks.create(fluid.getFluid(), fluid.amount - amount);
            }
            return out;
        }
    }

    private static final class TestBasicMachine extends MTEBasicMachine {

        private static final sun.misc.Unsafe UNSAFE;

        static {
            try {
                Field unsafeField = sun.misc.Unsafe.class.getDeclaredField("theUnsafe");
                unsafeField.setAccessible(true);
                UNSAFE = (sun.misc.Unsafe) unsafeField.get(null);
            } catch (ReflectiveOperationException ex) {
                throw new RuntimeException(ex);
            }
        }

        TestBasicMachine() {
            super("test", 1, 1, null, null, 0, 0);
        }

        static TestBasicMachine allocate() {
            try {
                return (TestBasicMachine) UNSAFE.allocateInstance(TestBasicMachine.class);
            } catch (InstantiationException ex) {
                throw new RuntimeException(ex);
            }
        }

        @Override
        public ITexture[][][] getTextureSet(ITexture[] aTextures) {
            return new ITexture[0][][];
        }

        @Override
        public boolean doesFillContainers() {
            return false;
        }

        @Override
        public boolean doesEmptyContainers() {
            return false;
        }

        @Override
        public boolean canTankBeFilled() {
            return true;
        }

        @Override
        public boolean canTankBeEmptied() {
            return true;
        }

        @Override
        public IMetaTileEntity newMetaEntity(IGregTechTileEntity aTileEntity) {
            return null;
        }

        @Override
        public int getCapacity() {
            return 1000;
        }

        @Override
        public void markDirty() {}
    }

    /** Fake IFluidHandler with one or more FakeTanks, optional single direction and failure injection. */
    static final class FakeHandler implements IFluidHandler {

        final FakeTank[] tanks;
        ForgeDirection onlyDir;
        boolean fail;

        FakeHandler(FakeTank... tanks) {
            this.tanks = tanks;
        }

        private void check() {
            if (fail) throw new RuntimeException("handler boom");
        }

        private boolean wrongDir(ForgeDirection dir) {
            return onlyDir != null && onlyDir != dir;
        }

        @Override
        public int fill(ForgeDirection from, FluidStack resource, boolean doFill) {
            check();
            if (wrongDir(from)) return 0;
            int remaining = resource == null ? 0 : resource.amount;
            int total = 0;
            for (FakeTank tank : tanks) {
                if (remaining <= 0) break;
                int accepted = tank.fill(FluidStacks.copy(resource, remaining), doFill);
                total += accepted;
                remaining -= accepted;
            }
            return total;
        }

        @Override
        public FluidStack drain(ForgeDirection from, FluidStack resource, boolean doDrain) {
            if (resource == null) return null;
            check();
            if (wrongDir(from)) return null;
            Fluid first = null;
            for (FakeTank tank : tanks) {
                if (tank.getFluid() != null && tank.getFluid()
                    .getFluid() == resource.getFluid()) {
                    first = tank.getFluid()
                        .getFluid();
                    break;
                }
            }
            if (first == null) return null;
            return drainInternal(maxDrain(resource), doDrain, first);
        }

        private static int maxDrain(FluidStack resource) {
            return resource.amount;
        }

        @Override
        public FluidStack drain(ForgeDirection from, int maxDrain, boolean doDrain) {
            check();
            if (wrongDir(from)) return null;
            Fluid first = null;
            for (FakeTank tank : tanks) {
                if (tank.getFluid() != null && tank.getFluid().amount > 0) {
                    first = tank.getFluid()
                        .getFluid();
                    break;
                }
            }
            if (first == null) return null;
            return drainInternal(maxDrain, doDrain, first);
        }

        private FluidStack drainInternal(int maxDrain, boolean doDrain, Fluid fluid) {
            int remaining = maxDrain;
            int total = 0;
            for (FakeTank tank : tanks) {
                if (remaining <= 0) break;
                FluidStack current = tank.getFluid();
                if (current == null || current.getFluid() != fluid) continue;
                FluidStack out = tank.drain(remaining, doDrain);
                if (out != null) {
                    total += out.amount;
                    remaining -= out.amount;
                }
            }
            if (total <= 0) return null;
            return FluidStacks.create(fluid, total);
        }

        @Override
        public boolean canFill(ForgeDirection from, Fluid fluid) {
            check();
            return true;
        }

        @Override
        public boolean canDrain(ForgeDirection from, Fluid fluid) {
            check();
            return true;
        }

        @Override
        public FluidTankInfo[] getTankInfo(ForgeDirection from) {
            check();
            if (wrongDir(from)) return new FluidTankInfo[0];
            FluidTankInfo[] infos = new FluidTankInfo[tanks.length];
            for (int i = 0; i < tanks.length; i++) {
                infos[i] = new FluidTankInfo(tanks[i].getFluid(), tanks[i].getCapacity());
            }
            return infos;
        }
    }

    @Test
    public void handlerPortFillDrainRespectsSimulateCapacityAndType() {
        FakeTank tank = new FakeTank(1000);
        FakeHandler handler = new FakeHandler(tank);
        FluidPortAccess port = McFluidPorts.handlerPort(
            "c-tank",
            0,
            Roles.STORAGE,
            "tank",
            handler,
            Boolean.TRUE,
            Boolean.TRUE,
            ForgeDirection.UNKNOWN,
            false,
            CONVERTER);

        assertEquals("c-tank", port.ownerHandle());
        assertEquals(0, port.index());
        assertEquals(Roles.STORAGE, port.role());
        assertEquals("tank", port.label());
        assertEquals(1000, port.capacity());
        assertTrue(port.canInsert());
        assertTrue(port.canExtract());
        assertNull(port.get());

        assertEquals(300, port.fill(new FluidStackData("water", 300, "Water"), true));
        assertNull(tank.getFluid());
        assertNull(port.get());

        assertEquals(300, port.fill(new FluidStackData("water", 300, "Water"), false));
        assertEquals(300, port.get().amount);
        assertEquals("water", port.get().fluid);

        assertEquals(700, port.fill(new FluidStackData("water", 800, "Water"), false));
        assertEquals(1000, port.get().amount);
        assertEquals(0, port.fill(new FluidStackData("water", 5, "Water"), false));

        assertEquals(0, port.fill(new FluidStackData("lava", 100, "Lava"), false));
        assertEquals("water", port.get().fluid);

        FluidStackData simDrain = port.drain(200, true);
        assertEquals("water", simDrain.fluid);
        assertEquals(200, simDrain.amount);
        assertEquals(1000, port.get().amount);

        FluidStackData drained = port.drain(200, false);
        assertEquals(200, drained.amount);
        assertEquals(800, port.get().amount);
        assertEquals(800, port.drain(5000, false).amount);
        assertNull(port.get());
        assertNull(port.drain(10, false));
    }

    @Test
    public void handlerPortRespectsFlagsAndBrokenHandlersAreSafe() {
        FakeHandler handler = new FakeHandler(new FakeTank(500));
        FluidPortAccess noInsert = McFluidPorts.handlerPort(
            "c-1",
            0,
            Roles.OUTPUT,
            "out",
            handler,
            Boolean.FALSE,
            Boolean.TRUE,
            ForgeDirection.UNKNOWN,
            false,
            CONVERTER);
        assertFalse(noInsert.canInsert());
        assertEquals(0, noInsert.fill(new FluidStackData("water", 10, ""), false));

        FluidPortAccess noExtract = McFluidPorts.handlerPort(
            "c-2",
            0,
            Roles.INPUT,
            "in",
            new FakeHandler(new FakeTank(500)),
            Boolean.TRUE,
            Boolean.FALSE,
            ForgeDirection.UNKNOWN,
            false,
            CONVERTER);
        assertFalse(noExtract.canExtract());
        assertEquals(10, noExtract.fill(new FluidStackData("water", 10, ""), false));
        assertNull(noExtract.drain(10, false));
        assertNull(noExtract.drain(10, true));

        FakeHandler broken = new FakeHandler(new FakeTank(1000));
        broken.fail = true;
        FluidPortAccess brokenPort = McFluidPorts.handlerPort(
            "c-broken",
            0,
            Roles.STORAGE,
            "broken",
            broken,
            Boolean.TRUE,
            Boolean.TRUE,
            ForgeDirection.UNKNOWN,
            false,
            CONVERTER);
        assertEquals(0, brokenPort.capacity());
        assertNull(brokenPort.get());
        assertEquals(0, brokenPort.fill(new FluidStackData("water", 10, ""), false));
        assertNull(brokenPort.drain(10, false));
        assertTrue(brokenPort.canInsert());
        assertTrue(brokenPort.canExtract());
    }

    @Test
    public void multiTankHandlersExposeAggregateCapacityAndFirstFluid() {
        FakeHandler sameFluid = new FakeHandler(
            new FakeTank(FluidStacks.create(WATER, 200), 500),
            new FakeTank(FluidStacks.create(WATER, 100), 300));
        FluidPortAccess samePort = McFluidPorts.handlerPort(
            "c-multi",
            0,
            Roles.STORAGE,
            "multi",
            sameFluid,
            Boolean.TRUE,
            Boolean.TRUE,
            ForgeDirection.UNKNOWN,
            false,
            CONVERTER);
        assertEquals(800, samePort.capacity());
        FluidStackData same = samePort.get();
        assertEquals("water", same.fluid);
        assertEquals(300, same.amount);

        FakeHandler mixed = new FakeHandler(
            new FakeTank(FluidStacks.create(WATER, 200), 500),
            new FakeTank(FluidStacks.create(LAVA, 150), 300));
        FluidPortAccess mixedPort = McFluidPorts.handlerPort(
            "c-mixed",
            0,
            Roles.STORAGE,
            "mixed",
            mixed,
            Boolean.TRUE,
            Boolean.TRUE,
            ForgeDirection.UNKNOWN,
            false,
            CONVERTER);
        assertEquals(800, mixedPort.capacity());
        assertEquals("water", mixedPort.get().fluid);
        assertEquals(200, mixedPort.get().amount);
    }

    @Test
    public void directionResolutionFindsWorkingSideAndExplicitDirectionIsUsed() {
        FakeHandler handler = new FakeHandler(new FakeTank(FluidStacks.create(WATER, 100), 1000));
        handler.onlyDir = ForgeDirection.DOWN;
        assertEquals(ForgeDirection.DOWN, McFluidPorts.resolveDirection(handler));

        FluidPortAccess port = McFluidPorts.handlerPort(
            "c-side",
            0,
            Roles.STORAGE,
            "side",
            handler,
            null,
            null,
            ForgeDirection.DOWN,
            false,
            CONVERTER);
        assertTrue(port.canInsert());
        assertTrue(port.canExtract());
        assertEquals(100, port.get().amount);
        assertEquals(50, port.fill(new FluidStackData("water", 50, ""), false));
        assertEquals(50, port.drain(50, false).amount);
    }

    @Test
    public void tankPortDelegatesToIFluidTank() {
        IFluidTank tank = new FakeTank(500);
        FluidPortAccess port = McFluidPorts.tankPort("c-tank", 0, Roles.STORAGE, "tank", tank, null, null, CONVERTER);
        assertEquals(500, port.capacity());
        assertTrue(port.canInsert());
        assertTrue(port.canExtract());
        assertNull(port.get());

        assertEquals(200, port.fill(new FluidStackData("water", 200, "Water"), true));
        assertNull(port.get());
        assertEquals(200, port.fill(new FluidStackData("water", 200, "Water"), false));
        assertEquals(200, port.get().amount);
        assertEquals(0, port.fill(new FluidStackData("lava", 10, "Lava"), false));
        assertEquals(300, port.fill(new FluidStackData("water", 400, "Water"), false));
        assertEquals(500, port.get().amount);
        FluidStackData dry = port.drain(100, true);
        assertEquals(100, dry.amount);
        assertEquals(500, port.get().amount);
        assertEquals(100, port.drain(100, false).amount);
        assertEquals(400, port.get().amount);
        assertEquals(400, port.drain(1000, false).amount);
        assertNull(port.get());
    }

    @Test
    public void appendTilePortsBuildsStoragePortsForHandlersAndTanks() {
        assertTrue(McFluidPorts.isFluidTile(new FakeHandler(new FakeTank(1000))));
        assertTrue(McFluidPorts.isFluidTile(new FakeTank(1000)));
        assertFalse(McFluidPorts.isFluidTile(new Object()));

        FakeHandler handler = new FakeHandler(new FakeTank(FluidStacks.create(WATER, 250), 1000));
        List<FluidPortAccess> handlerPorts = new ArrayList<FluidPortAccess>();
        McFluidPorts.appendTilePorts(handlerPorts, "c-h", "tank", handler);
        assertEquals(1, handlerPorts.size());
        FluidPortAccess hp = handlerPorts.get(0);
        assertEquals("c-h", hp.ownerHandle());
        assertEquals(0, hp.index());
        assertEquals(Roles.STORAGE, hp.role());
        assertEquals("tank", hp.label());
        assertEquals(1000, hp.capacity());
        assertEquals(250, hp.get().amount);
        assertTrue(hp.canInsert());
        assertTrue(hp.canExtract());

        List<FluidPortAccess> tankPorts = new ArrayList<FluidPortAccess>();
        McFluidPorts.appendTilePorts(tankPorts, "c-t", "tank", new FakeTank(FluidStacks.create(WATER, 40), 100));
        assertEquals(1, tankPorts.size());
        assertEquals(
            100,
            tankPorts.get(0)
                .capacity());
        assertEquals(
            40,
            tankPorts.get(0)
                .get().amount);

        List<FluidPortAccess> none = new ArrayList<FluidPortAccess>();
        McFluidPorts.appendTilePorts(none, "c-n", "none", new Object());
        assertTrue(none.isEmpty());
    }

    @Test
    public void conversionAndNullSafeHelpers() {
        assertNull(McFluidPorts.toData(null));
        assertNull(McFluidPorts.toData(FluidStacks.create(WATER, 0)));
        FluidStackData data = McFluidPorts.toData(FluidStacks.create(WATER, 123));
        assertEquals("water", data.fluid);
        assertEquals(123, data.amount);
        assertNull(McFluidPorts.toStack(null));
        assertNull(McFluidPorts.toStack(new FluidStackData("water", 0, "")));
        assertNull(McFluidPorts.toStack(new FluidStackData("", 10, "")));
        assertEquals(ForgeDirection.UNKNOWN, McFluidPorts.resolveDirection(new FakeHandler()));
    }

    @Test
    public void basicMachineInputPortCanBeExtracted() {
        TestBasicMachine machine = TestBasicMachine.allocate();
        machine.setFillableStack(FluidStacks.create(WATER, 500));
        List<FluidPortAccess> ports = new ArrayList<FluidPortAccess>();
        McMteFluidPorts.appendMtePorts(ports, "c-machine", null, "fluid", machine);

        assertEquals(2, ports.size());
        FluidPortAccess input = ports.get(0);
        assertEquals(Roles.INPUT, input.role());
        assertEquals("fluid input", input.label());
        assertTrue(input.canInsert());
        assertTrue(input.canExtract());
        assertEquals("water", input.get().fluid);

        FluidStackData simulated = input.drain(200, true);
        assertEquals(200, simulated.amount);
        assertEquals(500, input.get().amount);

        assertEquals(300, input.drain(300, false).amount);
        assertEquals(200, input.get().amount);

        assertEquals(200, input.drain(1000, false).amount);
        assertNull(input.get());
        assertNull(machine.getFillableStack());
    }
}
