package com.koracan.tea.mc;

import java.util.List;

import net.minecraftforge.common.util.ForgeDirection;
import net.minecraftforge.fluids.FluidStack;

import com.koracan.tea.TeaMod;
import com.koracan.tea.ThrottledLog;
import com.koracan.tea.model.FluidPortAccess;
import com.koracan.tea.model.FluidStackData;
import com.koracan.tea.model.Roles;

import gregtech.api.interfaces.metatileentity.IMetaTileEntity;
import gregtech.api.metatileentity.implementations.MTEBasicMachine;
import gregtech.api.metatileentity.implementations.MTEBasicTank;
import gregtech.api.metatileentity.implementations.MTEHatchCokeOven;
import gregtech.api.metatileentity.implementations.MTEHatchInput;
import gregtech.api.metatileentity.implementations.MTEHatchOutput;
import gregtech.common.tileentities.machines.multi.MTECokeOven;

final class McMteFluidPorts {

    private static final ThrottledLog MTE_WARN = new ThrottledLog();

    private McMteFluidPorts() {}

    static String defaultMteRole(IMetaTileEntity mte) {
        if (mte == null) return Roles.STORAGE;
        if (mte instanceof MTEHatchCokeOven) {
            return ((MTEHatchCokeOven) mte).isInput() ? Roles.INPUT : Roles.OUTPUT;
        }
        if (mte instanceof MTEHatchInput) return Roles.INPUT;
        if (mte instanceof MTEHatchOutput) return Roles.OUTPUT;
        if (mte instanceof MTECokeOven) return Roles.OUTPUT;
        return Roles.STORAGE;
    }

    static boolean hasMteFluid(IMetaTileEntity mte) {
        if (mte == null) return false;
        try {
            if (mte instanceof MTEBasicMachine) return true;
            if (mteCapacity(mte) > 0) return true;
            return mte.getFluid() != null;
        } catch (RuntimeException ex) {
            return false;
        }
    }

    static int mteCapacity(IMetaTileEntity mte) {
        if (mte == null) return 0;
        int cap = 0;
        try {
            cap = mte.getCapacity();
        } catch (RuntimeException e) {
            MTE_WARN.warn("mte fluid: failed to read fluid capacity", e);
            cap = 0;
        }
        if (cap > 0) return cap;
        if (mte instanceof MTEBasicTank) {
            try {
                cap = ((MTEBasicTank) mte).getFluidTank()
                    .getCapacity();
            } catch (RuntimeException e) {
                MTE_WARN.warn("mte fluid: failed to read basic tank capacity", e);
                cap = 0;
            }
            if (cap > 0) return cap;
            try {
                cap = ((MTEBasicTank) mte).getRealCapacity();
            } catch (RuntimeException e) {
                MTE_WARN.warn("mte fluid: failed to read basic tank real capacity", e);
                cap = 0;
            }
        }
        return Math.max(0, cap);
    }

    static void appendMtePorts(List<FluidPortAccess> out, String owner, String role, String labelPrefix,
        IMetaTileEntity mte) {
        if (mte == null) return;
        try {
            if (mte instanceof MTEBasicMachine) {
                appendSplitMachinePorts(out, owner, labelPrefix, (MTEBasicMachine) mte);
                return;
            }
            int cap = mteCapacity(mte);
            FluidStackData current = null;
            try {
                current = McFluidPorts.toData(mte.getFluid());
            } catch (RuntimeException e) {
                TeaMod.LOG.debug("mte fluid: failed to read current MTE fluid", e);
                current = null;
            }
            if (cap <= 0 && current == null) return;
            boolean canInsert;
            boolean canExtract;
            if (mte instanceof MTEBasicTank) {
                MTEBasicTank tank = (MTEBasicTank) mte;
                try {
                    canInsert = tank.canTankBeFilled();
                } catch (RuntimeException ex) {
                    canInsert = false;
                }
                try {
                    canExtract = tank.canTankBeEmptied();
                } catch (RuntimeException ex) {
                    canExtract = false;
                }
            } else if (mte instanceof MTECokeOven) {
                canInsert = false;
                canExtract = true;
            } else {
                canInsert = cap > 0;
                canExtract = cap > 0;
            }
            String resolvedRole = role == null || role.isEmpty() ? defaultMteRole(mte) : role;
            out.add(new MteHandlerPort(owner, out.size(), resolvedRole, labelPrefix, mte, cap, canInsert, canExtract));
        } catch (RuntimeException e) {
            TeaMod.LOG.debug("mte fluid: failed to build fluid port for " + owner, e);
        }
    }

    private static void appendSplitMachinePorts(List<FluidPortAccess> out, String owner, String labelPrefix,
        MTEBasicMachine machine) {
        int cap = mteCapacity(machine);
        FluidStackData fillable = null;
        FluidStackData drainable = null;
        try {
            fillable = McFluidPorts.toData(machine.getFillableStack());
        } catch (RuntimeException e) {
            TeaMod.LOG.debug("mte fluid: failed to read machine fillable fluid", e);
            fillable = null;
        }
        try {
            drainable = McFluidPorts.toData(machine.getDrainableStack());
        } catch (RuntimeException e) {
            TeaMod.LOG.debug("mte fluid: failed to read machine drainable fluid", e);
            drainable = null;
        }
        boolean canFill;
        boolean canEmpty;
        try {
            canFill = machine.canTankBeFilled();
        } catch (RuntimeException ex) {
            canFill = false;
        }
        try {
            canEmpty = machine.canTankBeEmptied();
        } catch (RuntimeException ex) {
            canEmpty = false;
        }
        if (cap > 0 || fillable != null) {
            out.add(
                new SplitMtePort(
                    owner,
                    out.size(),
                    Roles.INPUT,
                    labelPrefix + " input",
                    machine,
                    cap,
                    true,
                    canFill,
                    canEmpty));
        }
        if (cap > 0 || drainable != null) {
            out.add(
                new SplitMtePort(
                    owner,
                    out.size(),
                    Roles.OUTPUT,
                    labelPrefix + " output",
                    machine,
                    cap,
                    false,
                    false,
                    canEmpty));
        }
    }

    private static final class MteHandlerPort extends McFluidPorts.BasePort {

        private final IMetaTileEntity mte;
        private final int capacity;
        private final boolean canInsert;
        private final boolean canExtract;

        MteHandlerPort(String owner, int index, String role, String label, IMetaTileEntity mte, int capacity,
            boolean canInsert, boolean canExtract) {
            super(owner, index, role, label);
            this.mte = mte;
            this.capacity = capacity;
            this.canInsert = canInsert;
            this.canExtract = canExtract;
        }

        @Override
        protected FluidStackData read() {
            return McFluidPorts.toData(mte.getFluid());
        }

        @Override
        protected int rawCapacity() {
            return capacity;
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
            FluidStack stack = McFluidPorts.toStack(fluid);
            if (stack == null) return 0;
            return mte.fill(ForgeDirection.UNKNOWN, stack, !simulate);
        }

        @Override
        protected FluidStackData rawDrain(int maxAmount, boolean simulate) {
            return McFluidPorts.toData(mte.drain(ForgeDirection.UNKNOWN, maxAmount, !simulate));
        }
    }

    private static final class SplitMtePort extends McFluidPorts.BasePort {

        private final MTEBasicMachine machine;
        private final int capacity;
        private final boolean input;
        private final boolean canInsert;
        private final boolean canExtract;

        SplitMtePort(String owner, int index, String role, String label, MTEBasicMachine machine, int capacity,
            boolean input, boolean canInsert, boolean canExtract) {
            super(owner, index, role, label);
            this.machine = machine;
            this.capacity = capacity;
            this.input = input;
            this.canInsert = canInsert;
            this.canExtract = canExtract;
        }

        @Override
        protected FluidStackData read() {
            return McFluidPorts.toData(input ? machine.getFillableStack() : machine.getDrainableStack());
        }

        @Override
        protected int rawCapacity() {
            return capacity;
        }

        @Override
        protected boolean insertAllowed() {
            return input && canInsert;
        }

        @Override
        protected boolean extractAllowed() {
            return canExtract;
        }

        @Override
        protected int rawFill(FluidStackData fluid, boolean simulate) {
            if (!input) return 0;
            FluidStack stack = McFluidPorts.toStack(fluid);
            if (stack == null) return 0;
            return machine.fill(ForgeDirection.UNKNOWN, stack, !simulate);
        }

        @Override
        protected FluidStackData rawDrain(int maxAmount, boolean simulate) {
            if (input) {
                FluidStack current = machine.getFillableStack();
                if (current == null || current.amount <= 0) return null;
                int amount = Math.min(maxAmount, current.amount);
                if (amount <= 0) return null;
                FluidStackData data = McFluidPorts.toData(current);
                if (data == null) return null;
                if (!simulate) {
                    if (amount >= current.amount) {
                        machine.setFillableStack(null);
                    } else {
                        current.amount -= amount;
                        machine.setFillableStack(current);
                    }
                    machine.markDirty();
                }
                return data.withAmount(amount);
            }
            return McFluidPorts.toData(machine.drain(ForgeDirection.UNKNOWN, maxAmount, !simulate));
        }
    }
}
