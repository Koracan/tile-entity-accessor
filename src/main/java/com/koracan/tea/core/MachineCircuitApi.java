package com.koracan.tea.core;

import com.google.gson.JsonObject;
import com.koracan.tea.model.TeaException;
import com.koracan.tea.model.WorldGateway;
import com.koracan.tea.rpc.ApiModule;
import com.koracan.tea.rpc.ApiRegistry;
import com.koracan.tea.rpc.RawRpcMethod;
import com.koracan.tea.rpc.RpcContext;
import com.koracan.tea.rpc.RpcException;

/** JSON-RPC module exposing {@code machine.circuit.get} and {@code machine.circuit.set}. */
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
        registry.register("machine.circuit.get", new RawRpcMethod() {

            @Override
            public Object invoke(JsonObject params, RpcContext ctx) {
                return get(params);
            }
        });
        registry.register("machine.circuit.set", new RawRpcMethod() {

            @Override
            public Object invoke(JsonObject params, RpcContext ctx) {
                return set(params);
            }
        });
    }

    public JsonObject get(JsonObject params) {
        try {
            return service.get(params);
        } catch (TeaException ex) {
            throw new RpcException(ex.code, ex.getMessage());
        }
    }

    public JsonObject set(JsonObject params) {
        try {
            return service.set(params);
        } catch (TeaException ex) {
            throw new RpcException(ex.code, ex.getMessage());
        }
    }
}
