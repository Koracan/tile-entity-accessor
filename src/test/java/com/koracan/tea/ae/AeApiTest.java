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

    private static AeNetworkReadAccess networkWith(final List<AeTopologyNode> nodes) {
        return new AeNetworkReadAccess() {

            @Override
            public List<AeNetworkSummary> listNetworks() {
                return Collections.<AeNetworkSummary>emptyList();
            }

            @Override
            public AeNetworkView readNetwork(String networkHandle) {
                if (!HANDLE.equals(networkHandle)) {
                    throw new TeaException(ErrorCodes.UNKNOWN_HANDLE, "Unknown AE network handle: " + networkHandle);
                }
                return new AeNetworkView(HANDLE, true, new AeEnergyInfo(1000.0, 2000.0, 4.5, 6.0), nodes);
            }

            @Override
            public AeResolveResult resolve(int dim, int x, int y, int z, Integer side) {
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

    private static Map<String, RawRpcMethod> networkMethods(AeNetworkReadAccess access) {
        return register(new AeApi(access, fakeStorageAccess(), ItemLookup.empty()));
    }

    private static List<String> stringList(JsonArray array) {
        List<String> out = new ArrayList<String>();
        for (int i = 0; i < array.size(); i++) {
            out.add(
                array.get(i)
                    .getAsString());
        }
        return out;
    }

    private static void assertArray(JsonArray actual, String... expected) {
        assertEquals(Arrays.asList(expected), stringList(actual));
    }

    private static void assertIntArray(JsonArray actual, int... expected) {
        assertEquals(expected.length, actual.size());
        for (int i = 0; i < expected.length; i++) {
            assertEquals(
                expected[i],
                actual.get(i)
                    .getAsInt());
        }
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
    public void networkGetRendersCompactNetworkTypesNodesLinksAndPaging() throws Exception {
        Map<String, RawRpcMethod> methods = methods();
        JsonObject result = (JsonObject) methods.get("ae.network.get")
            .invoke(json("{\"handle\":\"" + HANDLE + "\"}"), null);

        JsonObject network = result.getAsJsonObject("network");
        assertFalse(network.has("energy"));
        assertFalse(network.has("counts"));
        assertEquals(
            HANDLE,
            network.get("h")
                .getAsString());
        assertTrue(
            network.get("p")
                .getAsBoolean());
        JsonArray energy = network.getAsJsonArray("e");
        assertEquals(4, energy.size());
        assertEquals(
            1000.0,
            energy.get(0)
                .getAsDouble(),
            0.0);
        assertEquals(
            2000.0,
            energy.get(1)
                .getAsDouble(),
            0.0);
        assertEquals(
            4.5,
            energy.get(2)
                .getAsDouble(),
            0.0);
        assertEquals(
            6.0,
            energy.get(3)
                .getAsDouble(),
            0.0);
        JsonArray counts = network.getAsJsonArray("c");
        assertIntArray(counts, 2, 2, 2);
        assertEquals(
            0,
            result.get("dim")
                .getAsInt());
        assertFalse(
            result.get("truncated")
                .getAsBoolean());
        assertFalse(result.has("nextCursor"));

        JsonArray types = result.getAsJsonArray("types");
        assertEquals(2, types.size());
        assertArray(
            types.get(0)
                .getAsJsonArray(),
            "TileController",
            "ME Controller");
        assertArray(
            types.get(1)
                .getAsJsonArray(),
            "PartStorageBus",
            "Storage Bus");

        JsonArray nodes = result.getAsJsonArray("nodes");
        assertEquals(2, nodes.size());
        JsonArray a = nodes.get(0)
            .getAsJsonArray();
        assertEquals(7, a.size());
        assertEquals(
            "p-a",
            a.get(0)
                .getAsString());
        assertIntArray(
            a.get(1)
                .getAsJsonArray(),
            0,
            64,
            0);
        assertEquals(
            0,
            a.get(2)
                .getAsInt());
        assertEquals(
            "",
            a.get(3)
                .getAsString());
        assertEquals(
            "PREFERRED",
            a.get(4)
                .getAsString());
        assertEquals(
            "",
            a.get(5)
                .getAsString());
        JsonArray aLinks = a.get(6)
            .getAsJsonArray();
        assertEquals(1, aLinks.size());
        JsonArray aLink = aLinks.get(0)
            .getAsJsonArray();
        assertEquals(4, aLink.size());
        assertEquals(
            1,
            aLink.get(0)
                .getAsInt());
        assertEquals(
            "up",
            aLink.get(1)
                .getAsString());
        assertTrue(
            aLink.get(2)
                .getAsBoolean());
        assertEquals(
            32,
            aLink.get(3)
                .getAsInt());

        JsonArray b = nodes.get(1)
            .getAsJsonArray();
        assertEquals(
            "p-b",
            b.get(0)
                .getAsString());
        assertIntArray(
            b.get(1)
                .getAsJsonArray(),
            1,
            64,
            0);
        assertEquals(
            1,
            b.get(2)
                .getAsInt());
        assertEquals(
            "up",
            b.get(3)
                .getAsString());
        assertEquals(
            "",
            b.get(4)
                .getAsString());
        assertEquals(
            "xm",
            b.get(5)
                .getAsString());
        assertEquals(
            0,
            b.get(6)
                .getAsJsonArray()
                .size());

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
            0,
            paged.get("dim")
                .getAsInt());
        assertEquals(
            1,
            paged.getAsJsonArray("nodes")
                .size());
        assertIntArray(
            paged.getAsJsonObject("network")
                .getAsJsonArray("c"),
            2,
            2,
            2);
        JsonArray pagedNode = paged.getAsJsonArray("nodes")
            .get(0)
            .getAsJsonArray();
        JsonArray pagedLink = pagedNode.get(6)
            .getAsJsonArray()
            .get(0)
            .getAsJsonArray();
        assertEquals(4, pagedLink.size());
        assertTrue(
            pagedLink.get(0)
                .isJsonArray());
        JsonArray targetStub = pagedLink.get(0)
            .getAsJsonArray();
        assertEquals(
            "p-b",
            targetStub.get(0)
                .getAsString());
        assertIntArray(
            targetStub.get(1)
                .getAsJsonArray(),
            1,
            64,
            0);
        assertEquals(
            "up",
            pagedLink.get(1)
                .getAsString());
        assertTrue(
            pagedLink.get(2)
                .getAsBoolean());
        assertEquals(
            32,
            pagedLink.get(3)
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
        assertEquals(
            0,
            scoped.get("dim")
                .getAsInt());
        JsonArray scopedNode = scoped.getAsJsonArray("nodes")
            .get(0)
            .getAsJsonArray();
        assertEquals(
            "p-a",
            scopedNode.get(0)
                .getAsString());
        JsonArray scopedLink = scopedNode.get(6)
            .getAsJsonArray()
            .get(0)
            .getAsJsonArray();
        assertTrue(
            scopedLink.get(0)
                .isJsonArray());
        assertEquals(
            "p-b",
            scopedLink.get(0)
                .getAsJsonArray()
                .get(0)
                .getAsString());
        assertIntArray(
            scopedLink.get(0)
                .getAsJsonArray()
                .get(1)
                .getAsJsonArray(),
            1,
            64,
            0);
        assertEquals(
            "up",
            scopedLink.get(1)
                .getAsString());
        assertFalse(
            scopedLink.get(2)
                .getAsBoolean());
        assertEquals(
            32,
            scopedLink.get(3)
                .getAsInt());
        assertIntArray(
            scoped.getAsJsonObject("network")
                .getAsJsonArray("c"),
            2,
            1,
            1);

        JsonObject filtered = (JsonObject) methods.get("ae.network.get")
            .invoke(json("{\"handle\":\"" + HANDLE + "\",\"filter\":{\"type\":\"part\"}}"), null);
        assertEquals(
            1,
            filtered.getAsJsonArray("nodes")
                .size());
        assertEquals(
            0,
            filtered.get("dim")
                .getAsInt());
        JsonArray filteredTypes = filtered.getAsJsonArray("types");
        assertEquals(1, filteredTypes.size());
        assertArray(
            filteredTypes.get(0)
                .getAsJsonArray(),
            "PartStorageBus",
            "Storage Bus");
        JsonArray filteredNode = filtered.getAsJsonArray("nodes")
            .get(0)
            .getAsJsonArray();
        assertEquals(
            "p-b",
            filteredNode.get(0)
                .getAsString());
        assertIntArray(
            filteredNode.get(1)
                .getAsJsonArray(),
            1,
            64,
            0);
        assertEquals(
            0,
            filteredNode.get(2)
                .getAsInt());
        assertEquals(
            "up",
            filteredNode.get(3)
                .getAsString());
    }

    @Test
    public void networkGetEncodesInactiveStatusInvalidFlagsAndMissingChannels() throws Exception {
        AeTopologyLink linkWithoutChannels = new AeTopologyLink("p-x", new Pos(0, 9, 8, 7), -2, null);
        AeTopologyNode n1 = new AeTopologyNode(
            "p-1",
            new Pos(0, 1, 2, 3),
            0,
            "TypeA",
            "Name A",
            false,
            true,
            Arrays.asList(null, "", "PREFERRED", null, "NO_STORAGE"),
            Collections.singletonList(linkWithoutChannels));
        AeTopologyNode n2 = new AeTopologyNode(
            "p-2",
            new Pos(0, 1, 2, 4),
            4,
            "TypeA",
            "Name A",
            true,
            false,
            null,
            Collections.<AeTopologyLink>emptyList());
        AeTopologyNode n3 = new AeTopologyNode(
            "p-3",
            new Pos(0, 1, 2, 5),
            5,
            "TypeB",
            "Name B",
            false,
            false,
            Collections.<String>emptyList(),
            Collections.<AeTopologyLink>emptyList());
        Map<String, RawRpcMethod> methods = networkMethods(networkWith(Arrays.asList(n1, n2, n3)));
        JsonObject result = (JsonObject) methods.get("ae.network.get")
            .invoke(json("{\"handle\":\"" + HANDLE + "\"}"), null);

        assertEquals(
            0,
            result.get("dim")
                .getAsInt());
        JsonArray types = result.getAsJsonArray("types");
        assertEquals(2, types.size());
        assertArray(
            types.get(0)
                .getAsJsonArray(),
            "TypeA",
            "Name A");
        assertArray(
            types.get(1)
                .getAsJsonArray(),
            "TypeB",
            "Name B");

        JsonArray nodes = result.getAsJsonArray("nodes");
        assertEquals(3, nodes.size());
        JsonArray first = nodes.get(0)
            .getAsJsonArray();
        assertEquals(
            "p-1",
            first.get(0)
                .getAsString());
        assertEquals(
            0,
            first.get(2)
                .getAsInt());
        assertEquals(
            "down",
            first.get(3)
                .getAsString());
        assertEquals(
            "PREFERRED,NO_STORAGE",
            first.get(4)
                .getAsString());
        assertEquals(
            "x",
            first.get(5)
                .getAsString());
        JsonArray link = first.get(6)
            .getAsJsonArray()
            .get(0)
            .getAsJsonArray();
        assertEquals(3, link.size());
        assertTrue(
            link.get(0)
                .isJsonArray());
        assertEquals(
            "p-x",
            link.get(0)
                .getAsJsonArray()
                .get(0)
                .getAsString());
        assertIntArray(
            link.get(0)
                .getAsJsonArray()
                .get(1)
                .getAsJsonArray(),
            9,
            8,
            7);
        assertEquals(
            "",
            link.get(1)
                .getAsString());
        assertFalse(
            link.get(2)
                .getAsBoolean());

        JsonArray second = nodes.get(1)
            .getAsJsonArray();
        assertEquals(
            0,
            second.get(2)
                .getAsInt());
        assertEquals(
            "west",
            second.get(3)
                .getAsString());
        assertEquals(
            "",
            second.get(4)
                .getAsString());
        assertEquals(
            "m",
            second.get(5)
                .getAsString());

        JsonArray third = nodes.get(2)
            .getAsJsonArray();
        assertEquals(
            1,
            third.get(2)
                .getAsInt());
        assertEquals(
            "east",
            third.get(3)
                .getAsString());
        assertEquals(
            "",
            third.get(4)
                .getAsString());
        assertEquals(
            "xm",
            third.get(5)
                .getAsString());
    }

    @Test
    public void networkGetOmitsDimWhenMixedAndEncodesOutOfPageStubDimensions() throws Exception {
        AeTopologyLink outLink = new AeTopologyLink("p-out", new Pos(1, 9, 8, 7), 3, null);
        AeTopologyNode a = new AeTopologyNode(
            "p-a",
            new Pos(0, 1, 2, 3),
            1,
            "TypeA",
            "Name A",
            true,
            true,
            Collections.<String>emptyList(),
            Collections.singletonList(outLink));
        AeTopologyNode b = new AeTopologyNode(
            "p-b",
            new Pos(1, 4, 5, 6),
            -1,
            "TypeB",
            "Name B",
            true,
            true,
            Collections.<String>emptyList(),
            Collections.<AeTopologyLink>emptyList());
        Map<String, RawRpcMethod> methods = networkMethods(networkWith(Arrays.asList(a, b)));

        JsonObject single = (JsonObject) methods.get("ae.network.get")
            .invoke(json("{\"handle\":\"" + HANDLE + "\",\"limit\":1}"), null);
        assertFalse(single.has("dim"));
        assertEquals(
            1,
            single.getAsJsonArray("nodes")
                .size());
        JsonArray singleNode = single.getAsJsonArray("nodes")
            .get(0)
            .getAsJsonArray();
        assertEquals(
            "p-a",
            singleNode.get(0)
                .getAsString());
        assertIntArray(
            singleNode.get(1)
                .getAsJsonArray(),
            0,
            1,
            2,
            3);
        assertEquals(
            1,
            single.getAsJsonArray("types")
                .size());
        JsonArray singleLink = singleNode.get(6)
            .getAsJsonArray()
            .get(0)
            .getAsJsonArray();
        JsonArray stub = singleLink.get(0)
            .getAsJsonArray();
        assertEquals(
            "p-out",
            stub.get(0)
                .getAsString());
        assertIntArray(
            stub.get(1)
                .getAsJsonArray(),
            1,
            9,
            8,
            7);
        assertEquals(
            "south",
            singleLink.get(1)
                .getAsString());
        assertFalse(
            singleLink.get(2)
                .getAsBoolean());

        JsonObject all = (JsonObject) methods.get("ae.network.get")
            .invoke(json("{\"handle\":\"" + HANDLE + "\"}"), null);
        assertFalse(all.has("dim"));
        JsonArray nodes = all.getAsJsonArray("nodes");
        assertEquals(2, nodes.size());
        assertIntArray(
            nodes.get(0)
                .getAsJsonArray()
                .get(1)
                .getAsJsonArray(),
            0,
            1,
            2,
            3);
        assertIntArray(
            nodes.get(1)
                .getAsJsonArray()
                .get(1)
                .getAsJsonArray(),
            1,
            4,
            5,
            6);
        JsonArray types = all.getAsJsonArray("types");
        assertEquals(2, types.size());
        assertArray(
            types.get(0)
                .getAsJsonArray(),
            "TypeA",
            "Name A");
        assertArray(
            types.get(1)
                .getAsJsonArray(),
            "TypeB",
            "Name B");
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
    public void networkResolveValidatesParamsAndRendersCompactNodeTuples() throws Exception {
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
        assertEquals(
            0,
            result.get("dim")
                .getAsInt());
        JsonArray types = result.getAsJsonArray("types");
        assertEquals(2, types.size());
        assertArray(
            types.get(0)
                .getAsJsonArray(),
            "TileController",
            "ME Controller");
        assertArray(
            types.get(1)
                .getAsJsonArray(),
            "PartStorageBus",
            "Storage Bus");
        JsonArray nodes = result.getAsJsonArray("nodes");
        assertEquals(2, nodes.size());
        JsonArray first = nodes.get(0)
            .getAsJsonArray();
        assertEquals(
            "p-a",
            first.get(0)
                .getAsString());
        assertIntArray(
            first.get(1)
                .getAsJsonArray(),
            0,
            64,
            0);
        assertEquals(
            0,
            first.get(2)
                .getAsInt());
        assertEquals(
            "",
            first.get(3)
                .getAsString());
        JsonArray second = nodes.get(1)
            .getAsJsonArray();
        assertEquals(
            "p-b",
            second.get(0)
                .getAsString());
        assertIntArray(
            second.get(1)
                .getAsJsonArray(),
            0,
            64,
            0);
        assertEquals(
            1,
            second.get(2)
                .getAsInt());
        assertEquals(
            "up",
            second.get(3)
                .getAsString());

        JsonObject bySide = (JsonObject) methods.get("ae.network.resolve")
            .invoke(json("{\"pos\":{\"dim\":0,\"x\":0,\"y\":64,\"z\":0},\"side\":\"up\"}"), null);
        assertEquals(
            0,
            bySide.get("dim")
                .getAsInt());
        JsonArray bySideNodes = bySide.getAsJsonArray("nodes");
        assertEquals(1, bySideNodes.size());
        JsonArray only = bySideNodes.get(0)
            .getAsJsonArray();
        assertEquals(
            "p-b",
            only.get(0)
                .getAsString());
        assertEquals(
            0,
            only.get(2)
                .getAsInt());
        assertEquals(
            "up",
            only.get(3)
                .getAsString());
        assertArray(
            bySide.getAsJsonArray("types")
                .get(0)
                .getAsJsonArray(),
            "PartStorageBus",
            "Storage Bus");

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
    public void networkResolveOmitsDimForMixedOrEmptyNodes() {
        AeResolveResult mixed = new AeResolveResult(
            HANDLE,
            Arrays.asList(
                new AeResolvedNode("p-a", new Pos(0, 1, 2, 3), -1, "TypeA", "Name A"),
                new AeResolvedNode("p-b", new Pos(1, 1, 2, 4), 1, "TypeA", "Name A"),
                new AeResolvedNode("p-c", new Pos(1, 1, 2, 5), 2, "TypeB", "Name B")));
        JsonObject mixedJson = AeViews.networkResolve(mixed);
        assertFalse(mixedJson.has("dim"));
        JsonArray mixedTypes = mixedJson.getAsJsonArray("types");
        assertEquals(2, mixedTypes.size());
        assertArray(
            mixedTypes.get(0)
                .getAsJsonArray(),
            "TypeA",
            "Name A");
        assertArray(
            mixedTypes.get(1)
                .getAsJsonArray(),
            "TypeB",
            "Name B");
        JsonArray mixedNodes = mixedJson.getAsJsonArray("nodes");
        assertEquals(3, mixedNodes.size());
        assertIntArray(
            mixedNodes.get(0)
                .getAsJsonArray()
                .get(1)
                .getAsJsonArray(),
            0,
            1,
            2,
            3);
        assertEquals(
            "",
            mixedNodes.get(0)
                .getAsJsonArray()
                .get(3)
                .getAsString());
        assertIntArray(
            mixedNodes.get(1)
                .getAsJsonArray()
                .get(1)
                .getAsJsonArray(),
            1,
            1,
            2,
            4);
        assertEquals(
            0,
            mixedNodes.get(1)
                .getAsJsonArray()
                .get(2)
                .getAsInt());
        assertEquals(
            "up",
            mixedNodes.get(1)
                .getAsJsonArray()
                .get(3)
                .getAsString());
        assertIntArray(
            mixedNodes.get(2)
                .getAsJsonArray()
                .get(1)
                .getAsJsonArray(),
            1,
            1,
            2,
            5);
        assertEquals(
            1,
            mixedNodes.get(2)
                .getAsJsonArray()
                .get(2)
                .getAsInt());
        assertEquals(
            "north",
            mixedNodes.get(2)
                .getAsJsonArray()
                .get(3)
                .getAsString());

        JsonObject emptyJson = AeViews.networkResolve(new AeResolveResult(HANDLE, Collections.emptyList()));
        assertFalse(emptyJson.has("dim"));
        assertEquals(
            0,
            emptyJson.getAsJsonArray("types")
                .size());
        assertEquals(
            0,
            emptyJson.getAsJsonArray("nodes")
                .size());
    }

    @Test
    public void storageMethodsUseInjectedAccess() throws Exception {
        Map<String, RawRpcMethod> methods = methods();
        JsonObject list = (JsonObject) methods.get("ae.storage.list")
            .invoke(json("{\"handle\":\"" + HANDLE + "\"}"), null);
        assertFalse(list.has("resources"));
        assertEquals(
            2,
            list.get("matched")
                .getAsInt());
        assertArray(list.getAsJsonArray("items"), "minecraft:coal*16|Coal");
        assertArray(list.getAsJsonArray("fluids"), "~water*1000|Water");
        assertIntArray(list.getAsJsonArray("totalTypes"), 1, 1);
        assertFalse(list.has("nextCursor"));
        assertFalse(list.has("nbt"));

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
