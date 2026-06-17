package server.maps.nav;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

public final class NavGraph {
    private final List<NavNode> nodes;
    private final List<NavEdge> edges;
    private final Map<Integer, NavNode> nodesById;
    private final Map<Integer, List<NavEdge>> adjacency;
    private final Map<NavEdgeType, Long> edgeCountsByType;

    public NavGraph(Collection<NavNode> nodes, Collection<NavEdge> edges) {
        Objects.requireNonNull(nodes);
        Objects.requireNonNull(edges);

        this.nodes = List.copyOf(nodes);
        this.nodesById = indexNodes(this.nodes);
        this.edges = List.copyOf(edges);
        this.adjacency = indexEdges(this.nodesById, this.edges);
        this.edgeCountsByType = countEdgesByType(this.edges);
    }

    public List<NavNode> nodes() {
        return nodes;
    }

    public List<NavEdge> edges() {
        return edges;
    }

    public Optional<NavNode> node(int nodeId) {
        return Optional.ofNullable(nodesById.get(nodeId));
    }

    public NavNode requireNode(int nodeId) {
        NavNode node = nodesById.get(nodeId);
        if (node == null) {
            throw new IllegalArgumentException("unknown nav node id " + nodeId);
        }
        return node;
    }

    public List<NavEdge> outgoingEdges(int nodeId) {
        return adjacency.getOrDefault(nodeId, List.of());
    }

    public long edgeCount(NavEdgeType type) {
        return edgeCountsByType.getOrDefault(type, 0L);
    }

    public int minNodeId() {
        return nodes.stream()
                .mapToInt(NavNode::id)
                .min()
                .orElse(0);
    }

    public int maxNodeId() {
        return nodes.stream()
                .mapToInt(NavNode::id)
                .max()
                .orElse(0);
    }

    private static Map<Integer, NavNode> indexNodes(List<NavNode> nodes) {
        Map<Integer, NavNode> index = new LinkedHashMap<>();
        for (NavNode node : nodes) {
            if (index.put(node.id(), node) != null) {
                throw new IllegalArgumentException("duplicate nav node id " + node.id());
            }
        }
        return Collections.unmodifiableMap(index);
    }

    private static Map<Integer, List<NavEdge>> indexEdges(Map<Integer, NavNode> nodesById, List<NavEdge> edges) {
        Map<Integer, List<NavEdge>> mutable = new LinkedHashMap<>();
        for (Integer nodeId : nodesById.keySet()) {
            mutable.put(nodeId, new ArrayList<>());
        }

        for (NavEdge edge : edges) {
            if (!nodesById.containsKey(edge.fromNodeId())) {
                throw new IllegalArgumentException("edge references unknown from node " + edge.fromNodeId());
            }
            if (!nodesById.containsKey(edge.toNodeId())) {
                throw new IllegalArgumentException("edge references unknown to node " + edge.toNodeId());
            }
            mutable.get(edge.fromNodeId()).add(edge);
        }

        Map<Integer, List<NavEdge>> immutable = new LinkedHashMap<>();
        for (Map.Entry<Integer, List<NavEdge>> entry : mutable.entrySet()) {
            entry.getValue().sort(Comparator
                    .comparing((NavEdge edge) -> edge.type().ordinal())
                    .thenComparingInt(NavEdge::toNodeId)
                    .thenComparingDouble(NavEdge::cost));
            immutable.put(entry.getKey(), List.copyOf(entry.getValue()));
        }
        return Collections.unmodifiableMap(immutable);
    }

    private static Map<NavEdgeType, Long> countEdgesByType(List<NavEdge> edges) {
        Map<NavEdgeType, Long> counts = new EnumMap<>(NavEdgeType.class);
        for (NavEdge edge : edges) {
            counts.merge(edge.type(), 1L, Long::sum);
        }
        return Collections.unmodifiableMap(counts);
    }
}
