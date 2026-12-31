package com.koracan.tea.ae;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.junit.Test;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.koracan.tea.model.ErrorCodes;
import com.koracan.tea.model.FluidStackData;
import com.koracan.tea.model.ItemLookup;
import com.koracan.tea.model.ItemStackData;
import com.koracan.tea.model.Pos;
import com.koracan.tea.model.TeaException;
import com.koracan.tea.rpc.ApiRegistry;
import com.koracan.tea.rpc.RawRpcMethod;
import com.koracan.tea.rpc.RpcException;

public class AeApiTest {

    private static final String HANDLE = "n-0000000000000001";

    private static JsonObject json(String text) {
        return new JsonParser().parse(text)
            .getAsJsonObject();
    }

    private static AeNetworkReadAccess fakeNetworks() {
        return new AeNetworkReadAccess() {

            @Override
            public List<AeNetworkSummary> listNetworks() {
                return Collections.singletonList(new AeNetworkSummary(HANDLE, true, 2, 3, 1, 1, 0));
            }

            @Override
            public AeNetworkView readNetwork(String networkHandle) {
                if (!HANDLE.equals(networkHandle)) {
                    throw new TeaException(ErrorCodes.UNKNOWN_HANDLE, "Unknown AE network handle: " + networkHandle);
                }
                AeTopologyLink link = new AeTopologyLink("p-b", new Pos(0, 1, 64, 0), 1, Integer.valueOf(32));
                AeTopologyNode a = new AeTopologyNode(
                    "p-a",
                    new Pos(0, 0, 64, 0),
                    -1,
                    "TileController",
                    "ME Controller",
                    true,
                    true,
                    Arrays.asList("PREFERRED"),
                    Collections.singletonList(link));
                AeTopologyNode b = new AeTopologyNode(
                    "p-b",
                    new Pos(0, 1, 64, 0),
                    1,
                    "PartStorageBus",
                    "Storage Bus",
                    false,
                    false,
                    Collections.<String>emptyList(),
                    Collections.<AeTopologyLink>emptyList());
                return new AeNetworkView(HANDLE, true, new AeEnergyInfo(1000.0, 2000.0, 4.5, 6.0), Arrays.asList(a, b));
            }

            @Override
            public AeResolveResult resolve(int dim, int x, int y, int z, Integer side) {
                if (dim == 0 && x == 0 && y == 64 && z == 0) {
                    AeResolvedNode a = new AeResolvedNode(
                        "p-a",
                        new Pos(0, 0, 64, 0),
                        -1,
                        "TileController",
                        "ME Controller");
                    AeResolvedNode b = new AeResolvedNode(
                        "p-b",
                        new Pos(0, 0, 64, 0),
                        1,
                        "PartStorageBus",
                        "Storage Bus");
                    if (side == null) return new AeResolveResult(HANDLE, Arrays.asList(a, b));
                    if (side.intValue() == 1) return new AeResolveResult(HANDLE, Collections.singletonList(b));
                }
                throw new TeaException(ErrorCodes.UNKNOWN_HANDLE, "No AE node at position");
            }
        };
    }

    private static AeStorageReadAccess fakeStorageAccess() {
        return new AeStorageReadAccess() {

            @Override
            public AeStorageSnapshot snapshot(String networkHandle) {
                if (!HANDLE.equals(networkHandle)) {
                    throw new TeaException(ErrorCodes.UNKNOWN_HANDLE, "Unknown AE network handle: " + networkHandle);
                }
                List<AeStoredResource> items = new ArrayList<AeStoredResource>();
                items.add(
                    AeStoredResource.item(new ItemStackData("minecraft:coal", 0, 1, "Coal", null, ""), 16L, false));
                List<AeStoredResource> fluids = new ArrayList<AeStoredResource>();
                fluids.add(AeStoredResource.fluid(new FluidStackData("water", 1, "Water"), 1000L, false));
                return new AeStorageSnapshot(items, fluids);
            }
        };
    }

    private static Map<String, RawRpcMethod> register(AeApi api) {
        final Map<String, RawRpcMethod> methods = new LinkedHashMap<String, RawRpcMethod>();
        api.register(new ApiRegistry() {

            @Override
            public void register(String method, RawRpcMethod implementation) {
                methods.put(method, implementation);
            }
        });
        return methods;
    }

    private static Map<String, RawRpcMethod> methods() {
        return register(new AeApi(fakeNetworks(), fakeStorageAccess(), ItemLookup.empty()));
    }

    @Test
    public void registersExactlyTheCoreAeMethods() {
        Map<String, RawRpcMethod> methods = methods();
        assertEquals(5, methods.size());
        assertTrue(methods.containsKey("ae.list"));
        assertTrue(methods.containsKey("ae.network.get"));
        assertTrue(methods.containsKey("ae.network.resolve"));
        assertTrue(methods.containsKey("ae.storage.list"));
        assertTrue(methods.containsKey("ae.storage.get"));
        assertFalse(methods.containsKey("ae.inspect"));
    }

    @Test
    public void listNetworksReturnsNewSummaryShape() throws Exception {
        JsonObject result = (JsonObject) methods().get("ae.list")
            .invoke(new JsonObject(), null);
        JsonArray networks = result.getAsJsonArray("networks");
        assertEquals(1, networks.size());
        JsonObject network = networks.get(0)
            .getAsJsonObject();
        assertEquals(
            HANDLE,
            network.get("handle")
                .getAsString());
        assertTrue(
            network.get("powered")
                .getAsBoolean());
        assertEquals(
            2,
            network.get("nodeCount")
                .getAsInt());
        assertEquals(
            3,
            network.get("itemTypes")
                .getAsInt());
        assertEquals(
            1,
            network.get("fluidTypes")
                .getAsInt());
        assertEquals(
            1,
            network.get("craftingCpus")
                .getAsInt());
        assertEquals(
            0,
            network.get("busyCpus")
                .getAsInt());
        assertFalse(network.has("storageTypes"));
    }

    @Test
    public void networkGetRendersNetworkCountsNodesLinksAndPaging() throws Exception {
        Map<String, RawRpcMethod> methods = methods();
        JsonObject result = (JsonObject) methods.get("ae.network.get")
            .invoke(json("{\"handle\":\"" + HANDLE + "\"}"), null);
        JsonObject network = result.getAsJsonObject("network");
        assertEquals(
            HANDLE,
            network.get("handle")
                .getAsString());
        assertTrue(
            network.get("powered")
                .getAsBoolean());
        assertEquals(
            1000.0,
            network.getAsJsonObject("energy")
                .get("stored")
                .getAsDouble(),
            0.0);
        JsonObject counts = network.getAsJsonObject("counts");
        assertEquals(
            2,
            counts.get("total")
                .getAsInt());
        assertEquals(
            2,
            counts.get("inScope")
                .getAsInt());
        assertEquals(
            2,
            counts.get("matched")
                .getAsInt());
        assertFalse(
            result.get("truncated")
                .getAsBoolean());
        assertFalse(result.has("nextCursor"));
        JsonArray nodes = result.getAsJsonArray("nodes");
        assertEquals(2, nodes.size());
        JsonObject a = nodes.get(0)
            .getAsJsonObject();
        assertEquals(
            "p-a",
            a.get("handle")
                .getAsString());
        assertEquals(
            "TileController",
            a.get("type")
                .getAsString());
        assertEquals(
            "ME Controller",
            a.get("name")
                .getAsString());
        assertTrue(
            a.get("active")
                .getAsBoolean());
        assertTrue(
            a.get("meetsChannel")
                .getAsBoolean());
        assertFalse(a.has("side"));
        JsonObject pos = a.getAsJsonObject("pos");
        assertEquals(
            0,
            pos.get("dim")
                .getAsInt());
        assertEquals(
            64,
            pos.get("y")
                .getAsInt());
        assertEquals(
            "PREFERRED",
            a.getAsJsonArray("flags")
                .get(0)
                .getAsString());
        JsonObject link = a.getAsJsonArray("links")
            .get(0)
            .getAsJsonObject();
        assertEquals(
            "p-b",
            link.get("to")
                .getAsString());
        assertEquals(
            "up",
            link.get("side")
                .getAsString());
        assertTrue(
            link.get("inScope")
                .getAsBoolean());
        assertEquals(
            32,
            link.get("channels")
                .getAsInt());
        JsonObject b = nodes.get(1)
            .getAsJsonObject();
        assertEquals(
            "up",
            b.get("side")
                .getAsString());
        assertFalse(
            b.get("active")
                .getAsBoolean());

        JsonObject paged = (JsonObject) methods.get("ae.network.get")
            .invoke(json("{\"handle\":\"" + HANDLE + "\",\"limit\":1}"), null);
        assertTrue(
            paged.get("truncated")
                .getAsBoolean());
        assertEquals(
            "1",
            paged.get("nextCursor")
                .getAsString());
        assertEquals(
            1,
            paged.getAsJsonArray("nodes")
                .size());
        assertEquals(
            2,
            paged.getAsJsonObject("network")
                .getAsJsonObject("counts")
                .get("matched")
                .getAsInt());

        JsonObject scoped = (JsonObject) methods.get("ae.network.get")
            .invoke(
                json(
                    "{\"handle\":\"" + HANDLE
                        + "\",\"scope\":{\"box\":{\"dim\":0,\"min\":[0,64,0],\"max\":[0,64,0]}}}"),
                null);
        assertEquals(
            1,
            scoped.getAsJsonArray("nodes")
                .size());
        JsonObject scopedLink = scoped.getAsJsonArray("nodes")
            .get(0)
            .getAsJsonObject()
            .getAsJsonArray("links")
            .get(0)
            .getAsJsonObject();
        assertEquals(
            "p-b",
            scopedLink.get("to")
                .getAsString());
        assertFalse(
            scopedLink.get("inScope")
                .getAsBoolean());
        assertEquals(
            1,
            scoped.getAsJsonObject("network")
                .getAsJsonObject("counts")
                .get("inScope")
                .getAsInt());

        JsonObject filtered = (JsonObject) methods.get("ae.network.get")
            .invoke(json("{\"handle\":\"" + HANDLE + "\",\"filter\":{\"type\":\"part\"}}"), null);
        assertEquals(
            1,
            filtered.getAsJsonArray("nodes")
                .size());
        assertEquals(
            "PartStorageBus",
            filtered.getAsJsonArray("nodes")
                .get(0)
                .getAsJsonObject()
                .get("type")
                .getAsString());
    }

    @Test
    public void networkGetRejectsUnknownHandleAndInvalidParams() throws Exception {
        Map<String, RawRpcMethod> methods = methods();
        try {
            methods.get("ae.network.get")
                .invoke(json("{\"handle\":\"n-ffffffffffffffff\"}"), null);
            fail("expected TeaException");
        } catch (TeaException e) {
            assertEquals(ErrorCodes.UNKNOWN_HANDLE, e.code);
        }
        try {
            methods.get("ae.network.get")
                .invoke(new JsonObject(), null);
            fail("expected RpcException");
        } catch (RpcException e) {
            assertEquals(-32602, e.code);
        }
        try {
            methods.get("ae.network.get")
                .invoke(json("{\"handle\":\"" + HANDLE + "\",\"limit\":0}"), null);
            fail("expected RpcException");
        } catch (RpcException e) {
            assertEquals(-32602, e.code);
        }
        try {
            methods.get("ae.network.get")
                .invoke(json("{\"handle\":\"" + HANDLE + "\",\"scope\":{}}"), null);
            fail("expected RpcException");
        } catch (RpcException e) {
            assertEquals(-32602, e.code);
        }
    }

    @Test
    public void networkResolveValidatesParamsAndRendersNodeRefs() throws Exception {
        Map<String, RawRpcMethod> methods = methods();
        try {
            methods.get("ae.network.resolve")
                .invoke(new JsonObject(), null);
            fail("expected RpcException");
        } catch (RpcException e) {
            assertEquals(-32602, e.code);
        }
        JsonObject params = json("{\"pos\":{\"dim\":0,\"x\":0,\"y\":64,\"z\":0}}");
        JsonObject result = (JsonObject) methods.get("ae.network.resolve")
            .invoke(params, null);
        assertEquals(
            HANDLE,
            result.get("handle")
                .getAsString());
        JsonArray nodes = result.getAsJsonArray("nodes");
        assertEquals(2, nodes.size());
        assertEquals(
            "p-a",
            nodes.get(0)
                .getAsJsonObject()
                .get("handle")
                .getAsString());
        assertEquals(
            "up",
            nodes.get(1)
                .getAsJsonObject()
                .get("side")
                .getAsString());

        JsonObject bySide = (JsonObject) methods.get("ae.network.resolve")
            .invoke(json("{\"pos\":{\"dim\":0,\"x\":0,\"y\":64,\"z\":0},\"side\":\"up\"}"), null);
        assertEquals(
            1,
            bySide.getAsJsonArray("nodes")
                .size());
        assertEquals(
            "p-b",
            bySide.getAsJsonArray("nodes")
                .get(0)
                .getAsJsonObject()
                .get("handle")
                .getAsString());

        try {
            methods.get("ae.network.resolve")
                .invoke(json("{\"pos\":{\"dim\":0,\"x\":1,\"y\":2,\"z\":3}}"), null);
            fail("expected TeaException");
        } catch (TeaException e) {
            assertEquals(ErrorCodes.UNKNOWN_HANDLE, e.code);
        }
        try {
            methods.get("ae.network.resolve")
                .invoke(json("{\"pos\":{\"dim\":0,\"x\":0,\"y\":64,\"z\":0},\"side\":\"sideways\"}"), null);
            fail("expected RpcException");
        } catch (RpcException e) {
            assertEquals(-32602, e.code);
        }
        try {
            methods.get("ae.network.resolve")
                .invoke(json("{\"pos\":{\"dim\":0,\"x\":0,\"z\":0}}"), null);
            fail("expected RpcException");
        } catch (RpcException e) {
            assertEquals(-32602, e.code);
        }
    }

    @Test
    public void storageMethodsUseInjectedAccess() throws Exception {
        Map<String, RawRpcMethod> methods = methods();
        JsonObject list = (JsonObject) methods.get("ae.storage.list")
            .invoke(json("{\"handle\":\"" + HANDLE + "\"}"), null);
        assertEquals(
            2,
            list.get("matched")
                .getAsInt());
        JsonArray resources = list.getAsJsonArray("resources");
        assertEquals(
            "minecraft:coal",
            resources.get(0)
                .getAsJsonObject()
                .get("item")
                .getAsString());
        assertEquals(
            "water",
            resources.get(1)
                .getAsJsonObject()
                .get("fluid")
                .getAsString());

        JsonObject get = (JsonObject) methods.get("ae.storage.get")
            .invoke(
                json("{\"handle\":\"" + HANDLE + "\",\"resource\":{\"kind\":\"item\",\"item\":\"minecraft:coal\"}}"),
                null);
        assertEquals(
            16L,
            get.get("stored")
                .getAsLong());
        JsonObject fluidGet = (JsonObject) methods.get("ae.storage.get")
            .invoke(
                json("{\"handle\":\"" + HANDLE + "\",\"resource\":{\"kind\":\"fluid\",\"fluid\":\"water\"}}"),
                null);
        assertEquals(
            1000L,
            fluidGet.get("stored")
                .getAsLong());
    }
}
