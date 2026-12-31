package com.koracan.tea.ae;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import org.junit.Test;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.koracan.tea.model.ErrorCodes;
import com.koracan.tea.model.Pos;
import com.koracan.tea.model.TeaException;
import com.koracan.tea.rpc.RpcException;

public class AeTopologyQueryTest {

    private static AeTopologyNode node(String handle, Pos pos, int side, String type, String name, boolean active,
        boolean meetsChannel, String... linkTargets) {
        List<AeTopologyLink> links = new ArrayList<AeTopologyLink>();
        for (String target : linkTargets) {
            Pos targetPos = posFor(target);
            int targetSide = "p-d".equals(target) ? 1 : -1;
            links.add(new AeTopologyLink(target, targetPos, targetSide, Integer.valueOf(1)));
        }
        return new AeTopologyNode(
            handle,
            pos,
            side,
            type,
            name,
            active,
            meetsChannel,
            Collections.singletonList("FLAG"),
            links);
    }

    private static Pos posFor(String handle) {
        if ("p-a".equals(handle)) return new Pos(0, 0, 64, 0);
        if ("p-b".equals(handle)) return new Pos(0, 1, 64, 0);
        if ("p-c".equals(handle)) return new Pos(0, 2, 64, 0);
        if ("p-d".equals(handle)) return new Pos(0, 3, 64, 0);
        if ("p-e".equals(handle)) return new Pos(0, 10, 64, 0);
        if ("p-f".equals(handle)) return new Pos(1, 0, 64, 0);
        return new Pos(0, 0, 0, 0);
    }

    private static List<AeTopologyNode> fixture() {
        List<AeTopologyNode> nodes = new ArrayList<AeTopologyNode>();
        nodes.add(node("p-a", posFor("p-a"), -1, "TileController", "ME Controller", true, true, "p-b"));
        nodes.add(node("p-b", posFor("p-b"), -1, "TileDrive", "ME Drive", true, true, "p-a", "p-c", "p-e"));
        nodes.add(node("p-c", posFor("p-c"), -1, "TileInterface", "ME Interface", false, false, "p-b", "p-d"));
        nodes.add(node("p-d", posFor("p-d"), 1, "PartStorageBus", "Storage Bus", true, true, "p-c"));
        nodes.add(node("p-e", posFor("p-e"), -1, "TileExport", "Export Bus", true, false, "p-b"));
        nodes.add(node("p-f", posFor("p-f"), -1, "TileCrafting", "Crafting Storage", true, true));
        return nodes;
    }

    private static JsonObject json(String text) {
        return new JsonParser().parse(text)
            .getAsJsonObject();
    }

    private static AeTopologyScope scope(JsonObject scope) {
        if (scope == null) return AeTopologyScope.all();
        return AeTopologyParams.parseScope(AeRequestParams.nested(scope, "scope"));
    }

    private static AeTopologyFilter filter(JsonObject filter) {
        if (filter == null) return AeTopologyFilter.none();
        return AeTopologyParams.parseFilter(AeRequestParams.nested(filter, "filter"));
    }

    private static AeTopologyQuery.Page query(List<AeTopologyNode> nodes, JsonObject scope, JsonObject filter,
        int offset, int limit) {
        return AeTopologyQuery.query(nodes, scope(scope), filter(filter), offset, limit);
    }

    private static List<String> handles(AeTopologyQuery.Page page) {
        List<String> out = new ArrayList<String>();
        for (AeTopologyQuery.NodePage node : page.nodes) out.add(node.node.handle);
        return out;
    }

    @Test
    public void defaultScopeReturnsAllNodesDeterministicallyOrdered() {
        AeTopologyQuery.Page page = query(fixture(), null, null, 0, 200);
        assertEquals(6, page.total);
        assertEquals(6, page.inScope);
        assertEquals(6, page.matched);
        assertFalse(page.truncated);
        assertNull(page.nextCursor());
        assertEquals(Arrays.asList("p-a", "p-b", "p-c", "p-d", "p-e", "p-f"), handles(page));
        AeTopologyQuery.NodePage b = page.nodes.get(1);
        assertEquals(Arrays.asList("p-a", "p-c", "p-e"), linkTargets(b));
        for (AeTopologyQuery.LinkView view : b.links) assertTrue(view.inScope);
        assertEquals(Integer.valueOf(1), b.links.get(0).link.channels);
    }

    private static List<String> linkTargets(AeTopologyQuery.NodePage nodePage) {
        List<String> out = new ArrayList<String>();
        for (AeTopologyQuery.LinkView view : nodePage.links) out.add(view.link.to);
        return out;
    }

    @Test
    public void boxScopeKeepsBoundaryLinksAsOutOfScopeStubs() {
        JsonObject scope = json("{\"box\":{\"dim\":0,\"min\":[0,64,0],\"max\":[0,64,0]}}");
        AeTopologyQuery.Page page = query(fixture(), scope, null, 0, 200);
        assertEquals(6, page.total);
        assertEquals(1, page.inScope);
        assertEquals(1, page.matched);
        assertEquals(Collections.singletonList("p-a"), handles(page));
        AeTopologyQuery.NodePage a = page.nodes.get(0);
        assertEquals(1, a.links.size());
        AeTopologyQuery.LinkView link = a.links.get(0);
        assertEquals("p-b", link.link.to);
        assertEquals(new Pos(0, 1, 64, 0), link.link.pos);
        assertEquals(-1, link.link.side);
        assertFalse(link.inScope);
    }

    @Test
    public void boxScopeOnlyIncludesNodesInsideBox() {
        JsonObject scope = json("{\"box\":{\"dim\":0,\"min\":[0,64,0],\"max\":[2,64,0]}}");
        AeTopologyQuery.Page page = query(fixture(), scope, null, 0, 200);
        assertEquals(Arrays.asList("p-a", "p-b", "p-c"), handles(page));
        assertEquals(3, page.inScope);
        AeTopologyQuery.NodePage c = page.nodes.get(2);
        assertEquals(2, c.links.size());
        AeTopologyQuery.LinkView toD = c.links.get(1);
        assertEquals("p-d", toD.link.to);
        assertFalse(toD.inScope);
        assertTrue(c.links.get(0).inScope);
    }

    @Test
    public void aroundRadiusIsChebyshevWithinSameDimension() {
        JsonObject scope = json("{\"around\":{\"pos\":{\"dim\":0,\"x\":2,\"y\":64,\"z\":0},\"radius\":1}}");
        AeTopologyQuery.Page page = query(fixture(), scope, null, 0, 200);
        assertEquals(Arrays.asList("p-b", "p-c", "p-d"), handles(page));
        assertEquals(3, page.inScope);

        JsonObject exact = json("{\"around\":{\"pos\":{\"dim\":0,\"x\":2,\"y\":64,\"z\":0},\"radius\":0}}");
        AeTopologyQuery.Page exactPage = query(fixture(), exact, null, 0, 200);
        assertEquals(Collections.singletonList("p-c"), handles(exactPage));

        // Same block coordinates in another dimension are outside the radius scope.
        JsonObject otherDim = json("{\"around\":{\"pos\":{\"dim\":1,\"x\":0,\"y\":64,\"z\":0},\"radius\":0}}");
        AeTopologyQuery.Page otherPage = query(fixture(), otherDim, null, 0, 200);
        assertEquals(Collections.singletonList("p-f"), handles(otherPage));
    }

    @Test
    public void aroundHopsTraversesGridConnectionsFromNearestNode() {
        JsonObject scope = json("{\"around\":{\"pos\":{\"dim\":0,\"x\":1,\"y\":64,\"z\":0},\"hops\":1}}");
        AeTopologyQuery.Page page = query(fixture(), scope, null, 0, 200);
        assertEquals(Arrays.asList("p-a", "p-b", "p-c", "p-e"), handles(page));
        assertEquals(4, page.inScope);
        AeTopologyQuery.NodePage c = page.nodes.get(2);
        AeTopologyQuery.LinkView toD = c.links.get(1);
        assertEquals("p-d", toD.link.to);
        assertFalse(toD.inScope);

        JsonObject far = json("{\"around\":{\"pos\":{\"dim\":0,\"x\":100,\"y\":64,\"z\":0},\"hops\":1}}");
        AeTopologyQuery.Page farPage = query(fixture(), far, null, 0, 200);
        assertEquals(Arrays.asList("p-b", "p-e"), handles(farPage));
    }

    @Test
    public void fromScopeUsesNodeHandleAndHops() {
        JsonObject scope = json("{\"from\":{\"node\":\"p-c\",\"hops\":1}}");
        AeTopologyQuery.Page page = query(fixture(), scope, null, 0, 200);
        assertEquals(Arrays.asList("p-b", "p-c", "p-d"), handles(page));
        AeTopologyQuery.NodePage b = page.nodes.get(0);
        assertEquals(Arrays.asList("p-a", "p-c", "p-e"), linkTargets(b));
        assertFalse(b.links.get(0).inScope);
        assertTrue(b.links.get(1).inScope);
        assertFalse(b.links.get(2).inScope);

        JsonObject zero = json("{\"from\":{\"node\":\"p-a\",\"hops\":0}}");
        assertEquals(Collections.singletonList("p-a"), handles(query(fixture(), zero, null, 0, 200)));
    }

    @Test
    public void fromScopeRejectsNodeOutsideNetwork() {
        try {
            query(fixture(), json("{\"from\":{\"node\":\"p-missing\",\"hops\":1}}"), null, 0, 200);
            fail("expected TeaException");
        } catch (TeaException e) {
            assertEquals(ErrorCodes.UNKNOWN_HANDLE, e.code);
        }
    }

    @Test
    public void filtersMatchTypeNameActiveAndMeetsChannel() {
        assertEquals(
            Collections.singletonList("p-d"),
            handles(query(fixture(), null, json("{\"type\":\"PART\"}"), 0, 200)));
        assertEquals(
            Collections.singletonList("p-c"),
            handles(query(fixture(), null, json("{\"name\":\"interface\"}"), 0, 200)));
        assertEquals(
            Collections.singletonList("p-c"),
            handles(query(fixture(), null, json("{\"active\":false}"), 0, 200)));
        assertEquals(
            Arrays.asList("p-c", "p-e"),
            handles(query(fixture(), null, json("{\"meetsChannel\":false}"), 0, 200)));
        AeTopologyQuery.Page combined = query(fixture(), null, json("{\"type\":\"tile\",\"active\":true}"), 0, 200);
        assertEquals(Arrays.asList("p-a", "p-b", "p-e", "p-f"), handles(combined));
        assertEquals(6, combined.inScope);
        assertEquals(4, combined.matched);
    }

    @Test
    public void pagingUsesDecimalOffsetAndReportsTruncation() {
        AeTopologyQuery.Page first = query(fixture(), null, null, 0, 2);
        assertEquals(Arrays.asList("p-a", "p-b"), handles(first));
        assertEquals(6, first.matched);
        assertTrue(first.truncated);
        assertEquals("2", first.nextCursor());

        AeTopologyQuery.Page second = query(fixture(), null, null, 2, 2);
        assertEquals(Arrays.asList("p-c", "p-d"), handles(second));
        assertTrue(second.truncated);
        assertEquals("4", second.nextCursor());

        AeTopologyQuery.Page third = query(fixture(), null, null, 4, 2);
        assertEquals(Arrays.asList("p-e", "p-f"), handles(third));
        assertFalse(third.truncated);
        assertNull(third.nextCursor());

        AeTopologyQuery.Page pastEnd = query(fixture(), null, null, 10, 2);
        assertTrue(pastEnd.nodes.isEmpty());
        assertEquals(6, pastEnd.matched);
        assertFalse(pastEnd.truncated);
        assertNull(pastEnd.nextCursor());
    }

    @Test
    public void limitAndCursorParsing() {
        assertEquals(200, AeTopologyParams.parseLimit(null));
        assertEquals(50, AeTopologyParams.parseLimit(Integer.valueOf(50)));
        assertEquals(1000, AeTopologyParams.parseLimit(Integer.valueOf(1000)));
        assertEquals(1000, AeTopologyParams.parseLimit(Integer.valueOf(5000)));
        assertInvalidLimit(Integer.valueOf(0));
        assertInvalidLimit(Integer.valueOf(-1));
        assertEquals(0, AeTopologyParams.parseCursor("0"));
        assertEquals(123, AeTopologyParams.parseCursor("123"));
        assertInvalidCursor("");
        assertInvalidCursor("-1");
        assertInvalidCursor("x");
        assertInvalidCursor("9999999999999");
    }

    private static void assertInvalidLimit(Integer limit) {
        try {
            AeTopologyParams.parseLimit(limit);
            fail("expected RpcException");
        } catch (RpcException e) {
            assertEquals(-32602, e.code);
        }
    }

    private static void assertInvalidCursor(String cursor) {
        try {
            AeTopologyParams.parseCursor(cursor);
            fail("expected RpcException");
        } catch (RpcException e) {
            assertEquals(-32602, e.code);
        }
    }

    @Test
    public void orderingIsIndependentOfInputOrderAndIncludesSide() {
        List<AeTopologyNode> nodes = new ArrayList<AeTopologyNode>();
        nodes.add(new AeTopologyNode("p-3", new Pos(0, 0, 0, 0), 1, "B", "B", true, true, null, null));
        nodes.add(new AeTopologyNode("p-1", new Pos(0, 0, 0, 0), -1, "Z", "Z", true, true, null, null));
        nodes.add(new AeTopologyNode("p-2", new Pos(0, 0, 0, 0), 0, "A", "A", true, true, null, null));
        AeTopologyQuery.Page page = query(nodes, null, null, 0, 200);
        assertEquals(Arrays.asList("p-1", "p-2", "p-3"), handles(page));
        Collections.reverse(nodes);
        AeTopologyQuery.Page reversed = query(nodes, null, null, 0, 200);
        assertEquals(Arrays.asList("p-1", "p-2", "p-3"), handles(reversed));
    }

    @Test
    public void invalidScopeAndFilterParametersAreRejected() {
        assertInvalid(
            json("{\"box\":{\"dim\":0,\"min\":[0,0,0],\"max\":[1,1,1]},\"from\":{\"node\":\"p-a\",\"hops\":1}}"),
            null);
        assertInvalid(new JsonObject(), null);
        assertInvalid(json("{\"box\":{\"dim\":0,\"min\":[2,0,0],\"max\":[1,1,1]}}"), null);
        assertInvalid(json("{\"box\":{\"min\":[0,0,0],\"max\":[1,1,1]}}"), null);
        assertInvalid(json("{\"box\":{\"dim\":0,\"min\":[0,0],\"max\":[1,1,1]}}"), null);
        assertInvalid(json("{\"around\":{\"pos\":{\"dim\":0,\"x\":0,\"y\":0,\"z\":0}}}"), null);
        assertInvalid(json("{\"around\":{\"pos\":{\"dim\":0,\"x\":0,\"y\":0,\"z\":0},\"radius\":-1}}"), null);
        assertInvalid(json("{\"around\":{\"hops\":1}}"), null);
        assertInvalid(json("{\"from\":{\"node\":\"p-a\"}}"), null);
        assertInvalid(json("{\"from\":{\"node\":\"p-a\",\"hops\":-1}}"), null);
        assertInvalid(json("{\"from\":{\"node\":\"\",\"hops\":1}}"), null);
        assertInvalid(null, json("{\"active\":\"yes\"}"));
        assertInvalid(null, json("{\"type\":5}"));
    }

    private static void assertInvalid(JsonObject scope, JsonObject filter) {
        try {
            query(fixture(), scope, filter, 0, 200);
            fail("expected RpcException");
        } catch (RpcException e) {
            assertEquals(-32602, e.code);
        }
    }

    @Test
    public void sideNameMappingCoversSixDirectionsOnly() {
        assertEquals("down", AeTopologyNode.sideName(0));
        assertEquals("up", AeTopologyNode.sideName(1));
        assertEquals("north", AeTopologyNode.sideName(2));
        assertEquals("south", AeTopologyNode.sideName(3));
        assertEquals("west", AeTopologyNode.sideName(4));
        assertEquals("east", AeTopologyNode.sideName(5));
        assertNull(AeTopologyNode.sideName(-1));
        assertNull(AeTopologyNode.sideName(6));
        assertEquals(Integer.valueOf(1), AeTopologyNode.sideOrdinal("UP"));
        assertNull(AeTopologyNode.sideOrdinal("sideways"));
        assertNotNull(AeTopologyNode.sideOrdinal("north"));
    }
}
