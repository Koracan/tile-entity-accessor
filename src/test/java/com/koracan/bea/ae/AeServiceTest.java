package com.koracan.bea.ae;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import java.util.LinkedHashMap;
import java.util.Map;

import net.minecraft.server.MinecraftServer;

import org.junit.Test;

import com.google.gson.JsonObject;
import com.koracan.bea.model.BeaException;
import com.koracan.bea.model.ErrorCodes;
import com.koracan.bea.rpc.ApiRegistry;
import com.koracan.bea.rpc.RpcException;
import com.koracan.bea.rpc.RpcMethod;

public class AeServiceTest {

    private static Map<String, RpcMethod> register(AeService service) {
        final Map<String, RpcMethod> methods = new LinkedHashMap<String, RpcMethod>();
        service.register(new ApiRegistry() {

            @Override
            public void register(String method, RpcMethod implementation) {
                methods.put(method, implementation);
            }
        });
        return methods;
    }

    private static AeService serverlessService() {
        return new AeService(new java.util.function.Supplier<MinecraftServer>() {

            @Override
            public MinecraftServer get() {
                return null;
            }
        });
    }

    @Test
    public void registersBothAeMethods() {
        Map<String, RpcMethod> methods = register(serverlessService());
        assertTrue(methods.containsKey("ae.list"));
        assertTrue(methods.containsKey("ae.inspect"));
        assertEquals(2, methods.size());
    }

    @Test
    public void listWithNoServerReturnsEmptyNetworks() throws Exception {
        Map<String, RpcMethod> methods = register(serverlessService());
        Object result = methods.get("ae.list")
            .invoke(new JsonObject(), null);
        assertNotNull(result);
        JsonObject json = (JsonObject) result;
        assertEquals(
            0,
            json.getAsJsonArray("networks")
                .size());
    }

    @Test
    public void inspectUnknownHandleThrowsUnknownHandleError() throws Exception {
        Map<String, RpcMethod> methods = register(serverlessService());
        JsonObject params = new JsonObject();
        params.addProperty("handle", "n-0000000000000000");
        try {
            methods.get("ae.inspect")
                .invoke(params, null);
            fail("expected BeaException");
        } catch (BeaException e) {
            assertEquals(ErrorCodes.UNKNOWN_HANDLE, e.code);
            assertTrue(
                e.getMessage()
                    .contains("n-0000000000000000"));
        }
    }

    @Test
    public void inspectValidatesParams() throws Exception {
        Map<String, RpcMethod> methods = register(serverlessService());
        assertInvalidParams(methods, null);
        assertInvalidParams(methods, new JsonObject());
        JsonObject numericHandle = new JsonObject();
        numericHandle.addProperty("handle", 12);
        assertInvalidParams(methods, numericHandle);
        JsonObject emptyHandle = new JsonObject();
        emptyHandle.addProperty("handle", "");
        assertInvalidParams(methods, emptyHandle);
        JsonObject badNbt = new JsonObject();
        badNbt.addProperty("handle", "n-0000000000000000");
        badNbt.addProperty("nbt", "yes");
        assertInvalidParams(methods, badNbt);
    }

    private static void assertInvalidParams(Map<String, RpcMethod> methods, JsonObject params) throws Exception {
        try {
            methods.get("ae.inspect")
                .invoke(params, null);
            fail("expected RpcException(-32602)");
        } catch (RpcException e) {
            assertEquals(-32602, e.code);
        }
    }

    @Test
    public void discoveryWithoutServerReturnsEmptyMap() {
        AeService service = serverlessService();
        assertTrue(
            service.discoverGrids()
                .isEmpty());
    }
}
