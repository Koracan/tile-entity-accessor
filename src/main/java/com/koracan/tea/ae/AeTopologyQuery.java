package com.koracan.tea.ae;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

import com.koracan.tea.model.ErrorCodes;
import com.koracan.tea.model.Pos;
import com.koracan.tea.model.TeaException;

public final class AeTopologyQuery {

    public static final int DEFAULT_LIMIT = 200;
    public static final int MAX_LIMIT = 1000;

    private AeTopologyQuery() {}

    public static final class LinkView {

        public final AeTopologyLink link;
        public final boolean inScope;

        LinkView(AeTopologyLink link, boolean inScope) {
            this.link = link;
            this.inScope = inScope;
        }
    }

    public static final class NodePage {

        public final AeTopologyNode node;
        public final List<LinkView> links;

        NodePage(AeTopologyNode node, List<LinkView> links) {
            this.node = node;
            this.links = Collections.unmodifiableList(new ArrayList<LinkView>(links));
        }
    }

    public static final class Page {

        public final int total;
        public final int inScope;
        public final int matched;
        public final boolean truncated;
        public final Integer nextOffset;
        public final List<NodePage> nodes;

        Page(int total, int inScope, int matched, boolean truncated, Integer nextOffset, List<NodePage> nodes) {
            this.total = total;
            this.inScope = inScope;
            this.matched = matched;
            this.truncated = truncated;
            this.nextOffset = nextOffset;
            this.nodes = Collections.unmodifiableList(new ArrayList<NodePage>(nodes));
        }

        public String nextCursor() {
            return nextOffset == null ? null : String.valueOf(nextOffset);
        }
    }

    public static Page query(List<AeTopologyNode> allNodes, AeTopologyScope scope, AeTopologyFilter filter, int offset,
        int limit) {
        if (offset < 0) throw ErrorCodes.invalidParams("parameter 'cursor' must be a non-negative integer");
        if (limit <= 0) throw ErrorCodes.invalidParams("parameter 'limit' must be a positive integer");
        AeTopologyScope effectiveScope = scope == null ? AeTopologyScope.all() : scope;
        AeTopologyFilter effectiveFilter = filter == null ? AeTopologyFilter.none() : filter;

        List<AeTopologyNode> sorted = new ArrayList<AeTopologyNode>();
        if (allNodes != null) {
            for (AeTopologyNode node : allNodes) {
                if (node != null) sorted.add(node);
            }
        }
        Collections.sort(sorted, NODE_ORDER);
        Map<String, AeTopologyNode> byHandle = new LinkedHashMap<String, AeTopologyNode>();
        for (AeTopologyNode node : sorted) byHandle.put(node.handle, node);
        Map<String, Set<String>> adjacency = buildAdjacency(sorted, byHandle);
        Set<String> scopeHandles = selectScope(effectiveScope, sorted, byHandle, adjacency);

        List<AeTopologyNode> matched = new ArrayList<AeTopologyNode>();
        for (AeTopologyNode node : sorted) {
            if (!scopeHandles.contains(node.handle)) continue;
            if (!filterMatches(effectiveFilter, node)) continue;
            matched.add(node);
        }

        int total = sorted.size();
        int inScope = scopeHandles.size();
        int matchedCount = matched.size();
        int start = Math.min(offset, matchedCount);
        int end = (int) Math.min((long) matchedCount, (long) start + (long) limit);
        List<NodePage> pages = new ArrayList<NodePage>();
        for (int i = start; i < end; i++) {
            AeTopologyNode node = matched.get(i);
            List<AeTopologyLink> links = new ArrayList<AeTopologyLink>(node.links);
            Collections.sort(links, LINK_ORDER);
            List<LinkView> views = new ArrayList<LinkView>();
            for (AeTopologyLink link : links) {
                if (link == null) continue;
                views.add(new LinkView(link, scopeHandles.contains(link.to)));
            }
            pages.add(new NodePage(node, views));
        }
        boolean truncated = end < matchedCount;
        Integer nextOffset = truncated ? Integer.valueOf(end) : null;
        return new Page(total, inScope, matchedCount, truncated, nextOffset, pages);
    }

    private static boolean filterMatches(AeTopologyFilter filter, AeTopologyNode node) {
        if (filter.type != null) {
            String t = node.type.toLowerCase(Locale.ROOT);
            if (!t.contains(filter.type.toLowerCase(Locale.ROOT))) return false;
        }
        if (filter.name != null) {
            String n = node.name.toLowerCase(Locale.ROOT);
            if (!n.contains(filter.name.toLowerCase(Locale.ROOT))) return false;
        }
        if (filter.active != null && node.active != filter.active.booleanValue()) return false;
        if (filter.meetsChannel != null && node.meetsChannel != filter.meetsChannel.booleanValue()) return false;
        return true;
    }

    private static Map<String, Set<String>> buildAdjacency(List<AeTopologyNode> sorted,
        Map<String, AeTopologyNode> byHandle) {
        Map<String, Set<String>> adjacency = new HashMap<String, Set<String>>();
        for (AeTopologyNode node : sorted) {
            Set<String> own = adjacency.get(node.handle);
            if (own == null) {
                own = new LinkedHashSet<String>();
                adjacency.put(node.handle, own);
            }
            for (AeTopologyLink link : node.links) {
                if (link == null) continue;
                if (!byHandle.containsKey(link.to)) continue;
                own.add(link.to);
                Set<String> other = adjacency.get(link.to);
                if (other == null) {
                    other = new LinkedHashSet<String>();
                    adjacency.put(link.to, other);
                }
                other.add(node.handle);
            }
        }
        return adjacency;
    }

    private static Set<String> selectScope(AeTopologyScope scope, List<AeTopologyNode> sorted,
        Map<String, AeTopologyNode> byHandle, Map<String, Set<String>> adjacency) {
        Set<String> selected = new LinkedHashSet<String>();
        if ("all".equals(scope.kind)) {
            for (AeTopologyNode node : sorted) selected.add(node.handle);
            return selected;
        }
        if ("box".equals(scope.kind)) {
            for (AeTopologyNode node : sorted) {
                if (scope.box.contains(node.pos)) selected.add(node.handle);
            }
            return selected;
        }
        if ("around".equals(scope.kind)) {
            Set<String> hopsSet = null;
            if (scope.hops != null) {
                AeTopologyNode anchor = nearestNode(sorted, scope.aroundPos);
                hopsSet = anchor == null ? Collections.<String>emptySet()
                    : bfs(byHandle, adjacency, anchor.handle, scope.hops.intValue());
            }
            for (AeTopologyNode node : sorted) {
                boolean ok = true;
                if (scope.radius != null) {
                    Pos p = node.pos;
                    Pos a = scope.aroundPos;
                    if (p.dim != a.dim) {
                        ok = false;
                    } else {
                        int dx = Math.abs(p.x - a.x);
                        int dy = Math.abs(p.y - a.y);
                        int dz = Math.abs(p.z - a.z);
                        int max = Math.max(dx, Math.max(dy, dz));
                        if (max > scope.radius.intValue()) ok = false;
                    }
                }
                if (ok && hopsSet != null && !hopsSet.contains(node.handle)) ok = false;
                if (ok) selected.add(node.handle);
            }
            return selected;
        }
        AeTopologyNode anchor = byHandle.get(scope.fromNode);
        if (anchor == null) {
            throw new TeaException(
                ErrorCodes.UNKNOWN_HANDLE,
                "Node handle " + scope.fromNode + " does not belong to the AE network");
        }
        selected.addAll(bfs(byHandle, adjacency, anchor.handle, scope.fromHops));
        return selected;
    }

    private static AeTopologyNode nearestNode(List<AeTopologyNode> sorted, Pos anchor) {
        AeTopologyNode best = null;
        long bestDist = Long.MAX_VALUE;
        for (AeTopologyNode node : sorted) {
            if (node.pos.dim != anchor.dim) continue;
            long dx = (long) node.pos.x - (long) anchor.x;
            long dy = (long) node.pos.y - (long) anchor.y;
            long dz = (long) node.pos.z - (long) anchor.z;
            long dist = dx * dx + dy * dy + dz * dz;
            if (dist < bestDist) {
                bestDist = dist;
                best = node;
            }
        }
        return best;
    }

    private static Set<String> bfs(Map<String, AeTopologyNode> byHandle, Map<String, Set<String>> adjacency,
        String start, int maxHops) {
        Set<String> visited = new LinkedHashSet<String>();
        if (!byHandle.containsKey(start)) return visited;
        ArrayDeque<String> queue = new ArrayDeque<String>();
        Map<String, Integer> depth = new HashMap<String, Integer>();
        visited.add(start);
        depth.put(start, Integer.valueOf(0));
        queue.add(start);
        while (!queue.isEmpty()) {
            String current = queue.removeFirst();
            int d = depth.get(current)
                .intValue();
            if (d >= maxHops) continue;
            Set<String> neighbors = adjacency.get(current);
            if (neighbors == null) continue;
            for (String next : neighbors) {
                if (!byHandle.containsKey(next)) continue;
                if (visited.add(next)) {
                    depth.put(next, Integer.valueOf(d + 1));
                    queue.addLast(next);
                }
            }
        }
        return visited;
    }

    private static final Comparator<AeTopologyNode> NODE_ORDER = new Comparator<AeTopologyNode>() {

        @Override
        public int compare(AeTopologyNode a, AeTopologyNode b) {
            int cmp = Integer.compare(a.pos.dim, b.pos.dim);
            if (cmp != 0) return cmp;
            cmp = Integer.compare(a.pos.x, b.pos.x);
            if (cmp != 0) return cmp;
            cmp = Integer.compare(a.pos.y, b.pos.y);
            if (cmp != 0) return cmp;
            cmp = Integer.compare(a.pos.z, b.pos.z);
            if (cmp != 0) return cmp;
            cmp = Integer.compare(a.side, b.side);
            if (cmp != 0) return cmp;
            cmp = a.type.compareTo(b.type);
            if (cmp != 0) return cmp;
            return a.handle.compareTo(b.handle);
        }
    };

    private static final Comparator<AeTopologyLink> LINK_ORDER = new Comparator<AeTopologyLink>() {

        @Override
        public int compare(AeTopologyLink a, AeTopologyLink b) {
            int cmp = a.to.compareTo(b.to);
            if (cmp != 0) return cmp;
            cmp = Integer.compare(a.side, b.side);
            if (cmp != 0) return cmp;
            cmp = Integer.compare(a.pos.dim, b.pos.dim);
            if (cmp != 0) return cmp;
            cmp = Integer.compare(a.pos.x, b.pos.x);
            if (cmp != 0) return cmp;
            cmp = Integer.compare(a.pos.y, b.pos.y);
            if (cmp != 0) return cmp;
            cmp = Integer.compare(a.pos.z, b.pos.z);
            if (cmp != 0) return cmp;
            int ca = a.channels == null ? -1 : a.channels.intValue();
            int cb = b.channels == null ? -1 : b.channels.intValue();
            return Integer.compare(ca, cb);
        }
    };
}
