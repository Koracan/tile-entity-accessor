package com.koracan.tea.core;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;

import com.koracan.tea.model.CircuitSlotAccess;
import com.koracan.tea.model.ContainerAccess;
import com.koracan.tea.model.ErrorCodes;
import com.koracan.tea.model.TeaException;
import com.koracan.tea.model.WorldGateway;
import com.koracan.tea.world.WriteTransaction;
import com.koracan.tea.world.WriteTransactionException;

public final class MachineCircuitService {

    private final WorldGateway gateway;

    public MachineCircuitService(WorldGateway gateway) {
        this.gateway = Objects.requireNonNull(gateway, "gateway");
    }

    public MachineCircuitResult get(CircuitGetRequest request) {
        ContainerAccess access = gateway.open(request.handle);
        String handle = access.handle() == null ? request.handle : access.handle();
        List<CircuitSlotAccess> circuits = filterOwner(circuitsOf(access), request.owner, handle);
        return new MachineCircuitResult(handle, views(circuits));
    }

    public MachineCircuitResult set(CircuitSetRequest request) {
        ContainerAccess access = gateway.open(request.handle);
        String handle = access.handle() == null ? request.handle : access.handle();
        List<CircuitSlotAccess> all = circuitsOf(access);
        if (all.isEmpty()) {
            throw new TeaException(ErrorCodes.UNSUPPORTED, "Handle " + handle + " has no configurable virtual circuit");
        }
        CircuitSlotAccess target = selectTarget(all, request.owner, handle);
        if (request.circuit < CircuitSlotAccess.NO_CIRCUIT || request.circuit > target.maxCircuit()) {
            throw ErrorCodes.invalidParams(
                "parameter 'circuit' must be between " + CircuitSlotAccess.NO_CIRCUIT + " and " + target.maxCircuit());
        }
        final int previous = target.circuit();
        WriteTransaction transaction = new WriteTransaction();
        try {
            transaction
                .apply("machine circuit", () -> target.setCircuit(request.circuit), () -> target.setCircuit(previous));
            transaction.commit();
        } catch (WriteTransactionException failure) {
            Throwable cause = failure.failure() == null ? failure : failure.failure();
            if (cause instanceof IllegalArgumentException) {
                throw ErrorCodes.invalidParams(cause.getMessage());
            }
            throw new TeaException(
                ErrorCodes.INTERNAL,
                "Failed to configure virtual circuit for handle " + handle + ": " + cause,
                cause);
        }
        return new MachineCircuitResult(handle, views(all));
    }

    private static List<CircuitSlotView> views(List<CircuitSlotAccess> circuits) {
        List<CircuitSlotView> out = new ArrayList<CircuitSlotView>();
        for (CircuitSlotAccess circuit : circuits) {
            if (circuit == null) continue;
            out.add(CircuitSlotView.of(circuit));
        }
        return out;
    }

    private static List<CircuitSlotAccess> circuitsOf(ContainerAccess access) {
        List<CircuitSlotAccess> circuits = access == null ? null : access.circuits();
        if (circuits == null || circuits.isEmpty()) return Collections.emptyList();
        return circuits;
    }

    private static List<CircuitSlotAccess> filterOwner(List<CircuitSlotAccess> circuits, String owner, String handle) {
        if (owner == null) return circuits;
        List<CircuitSlotAccess> matches = new ArrayList<CircuitSlotAccess>();
        for (CircuitSlotAccess circuit : circuits) {
            if (circuit == null) continue;
            if (owner.equals(circuit.ownerHandle())) matches.add(circuit);
        }
        if (matches.isEmpty()) {
            throw ErrorCodes.invalidParams("unknown circuit owner '" + owner + "' for handle " + handle);
        }
        return matches;
    }

    private static CircuitSlotAccess selectTarget(List<CircuitSlotAccess> circuits, String owner, String handle) {
        if (owner != null) return filterOwner(circuits, owner, handle).get(0);
        List<CircuitSlotAccess> nonNull = new ArrayList<CircuitSlotAccess>();
        for (CircuitSlotAccess circuit : circuits) {
            if (circuit != null) nonNull.add(circuit);
        }
        if (nonNull.size() == 1) return nonNull.get(0);
        throw ErrorCodes.invalidParams("multiple configurable circuits for handle " + handle + "; specify 'owner'");
    }
}
