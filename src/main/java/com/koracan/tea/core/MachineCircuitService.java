package com.koracan.tea.core;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;

import com.google.gson.JsonObject;
import com.koracan.tea.model.CircuitSlotAccess;
import com.koracan.tea.model.ContainerAccess;
import com.koracan.tea.model.ErrorCodes;
import com.koracan.tea.model.TeaException;
import com.koracan.tea.model.WorldGateway;

/** Reads and updates GT machine/part virtual programming circuit slots through {@link WorldGateway}. */
public final class MachineCircuitService {

    private final WorldGateway gateway;

    public MachineCircuitService(WorldGateway gateway) {
        this.gateway = Objects.requireNonNull(gateway, "gateway");
    }

    public JsonObject get(JsonObject params) {
        JsonObject p = params == null ? new JsonObject() : params;
        String handle = JsonParams.requireNonEmptyString(p, "handle", "handle");
        String owner = optionalOwner(p);
        ContainerAccess access = gateway.open(handle);
        List<CircuitSlotAccess> circuits = filterOwner(circuitsOf(access), owner, access.handle());
        JsonObject out = new JsonObject();
        out.addProperty("handle", access.handle() == null ? handle : access.handle());
        out.add("circuits", CircuitJson.circuitsJson(circuits));
        return out;
    }

    public JsonObject set(JsonObject params) {
        JsonObject p = params == null ? new JsonObject() : params;
        String handle = JsonParams.requireNonEmptyString(p, "handle", "handle");
        String owner = optionalOwner(p);
        if (!JsonParams.has(p, "circuit")) throw JsonParams.invalid("missing required parameter 'circuit'");
        int circuit = JsonParams.asInt(p.get("circuit"), "circuit");
        if (circuit < CircuitSlotAccess.NO_CIRCUIT || circuit > CircuitSlotAccess.MAX_CIRCUIT) {
            throw JsonParams.invalid(
                "parameter 'circuit' must be between " + CircuitSlotAccess.NO_CIRCUIT
                    + " and "
                    + CircuitSlotAccess.MAX_CIRCUIT);
        }

        ContainerAccess access = gateway.open(handle);
        List<CircuitSlotAccess> all = circuitsOf(access);
        if (all.isEmpty()) {
            throw new TeaException(
                ErrorCodes.UNSUPPORTED,
                "Handle " + (access.handle() == null ? handle : access.handle())
                    + " has no configurable virtual circuit");
        }
        CircuitSlotAccess target = selectTarget(all, owner, access.handle());
        if (circuit > target.maxCircuit()) {
            throw JsonParams.invalid(
                "parameter 'circuit' must be between " + CircuitSlotAccess.NO_CIRCUIT + " and " + target.maxCircuit());
        }
        try {
            target.setCircuit(circuit);
        } catch (IllegalArgumentException ex) {
            throw JsonParams.invalid(ex.getMessage());
        } catch (RuntimeException ex) {
            throw new TeaException(
                ErrorCodes.INTERNAL,
                "Failed to configure virtual circuit for handle " + (access.handle() == null ? handle : access.handle())
                    + ": "
                    + ex,
                ex);
        }
        JsonObject out = new JsonObject();
        out.addProperty("handle", access.handle() == null ? handle : access.handle());
        out.add("circuits", CircuitJson.circuitsJson(all));
        return out;
    }

    private static String optionalOwner(JsonObject p) {
        String owner = JsonParams.optionalString(p, "owner", "owner");
        if (owner != null && owner.isEmpty()) throw JsonParams.invalid("parameter 'owner' must not be empty");
        return owner;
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
            throw JsonParams.invalid("unknown circuit owner '" + owner + "' for handle " + handle);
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
        throw JsonParams.invalid("multiple configurable circuits for handle " + handle + "; specify 'owner'");
    }
}
