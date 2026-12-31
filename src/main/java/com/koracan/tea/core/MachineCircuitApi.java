package com.koracan.tea.core;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.koracan.tea.model.CircuitSlotAccess;
import com.koracan.tea.model.ErrorCodes;
import com.koracan.tea.model.TeaException;
import com.koracan.tea.model.WorldGateway;
import com.koracan.tea.rpc.ApiModule;
import com.koracan.tea.rpc.ApiRegistry;
import com.koracan.tea.rpc.Params;
import com.koracan.tea.rpc.RpcContext;
import com.koracan.tea.rpc.RpcException;
import com.koracan.tea.rpc.RpcMethod;

public final class MachineCircuitApi implements ApiModule {

    private final MachineCircuitService service;

    public MachineCircuitApi(WorldGateway gateway) {
        this(new MachineCircuitService(gateway));
    }

    public MachineCircuitApi(MachineCircuitService service) {
        if (service == null) throw new IllegalArgumentException("service must not be null");
        this.service = service;
    }

    @Override
    public void register(ApiRegistry registry) {
        registry.register("machine.circuit.get", new RpcMethod<CircuitGetRequest, MachineCircuitResult>() {

            @Override
            public CircuitGetRequest parse(Params params) {
                return parseGet(params);
            }

            @Override
            public MachineCircuitResult invoke(CircuitGetRequest request, RpcContext ctx) {
                return invokeGet(request);
            }

            @Override
            public JsonElement encode(MachineCircuitResult result) {
                return CoreViews.circuitResultJson(result);
            }
        });
        registry.register("machine.circuit.set", new RpcMethod<CircuitSetRequest, MachineCircuitResult>() {

            @Override
            public CircuitSetRequest parse(Params params) {
                return parseSet(params);
            }

            @Override
            public MachineCircuitResult invoke(CircuitSetRequest request, RpcContext ctx) {
                return invokeSet(request);
            }

            @Override
            public JsonElement encode(MachineCircuitResult result) {
                return CoreViews.circuitResultJson(result);
            }
        });
    }

    public JsonObject get(JsonObject params) {
        return CoreViews.circuitResultJson(invokeGet(parseGet(Params.of(params))));
    }

    public JsonObject set(JsonObject params) {
        return CoreViews.circuitResultJson(invokeSet(parseSet(Params.of(params))));
    }

    private static CircuitGetRequest parseGet(Params p) {
        String handle = p.requireNonEmptyString("handle");
        String owner = p.optionalNonEmptyString("owner");
        return new CircuitGetRequest(handle, owner);
    }

    private static CircuitSetRequest parseSet(Params p) {
        String handle = p.requireNonEmptyString("handle");
        String owner = p.optionalNonEmptyString("owner");
        int circuit = p.requireInt("circuit");
        if (circuit < CircuitSlotAccess.NO_CIRCUIT || circuit > CircuitSlotAccess.MAX_CIRCUIT) {
            throw ErrorCodes.invalidParams(
                "parameter 'circuit' must be between " + CircuitSlotAccess.NO_CIRCUIT
                    + " and "
                    + CircuitSlotAccess.MAX_CIRCUIT);
        }
        return new CircuitSetRequest(handle, owner, circuit);
    }

    private MachineCircuitResult invokeGet(CircuitGetRequest request) {
        try {
            return service.get(request);
        } catch (TeaException ex) {
            throw new RpcException(ex.code, ex.getMessage());
        }
    }

    private MachineCircuitResult invokeSet(CircuitSetRequest request) {
        try {
            return service.set(request);
        } catch (TeaException ex) {
            throw new RpcException(ex.code, ex.getMessage());
        }
    }
}
