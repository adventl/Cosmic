package server.maps.nav;

import server.maps.geometry.GeometryPoint;

import java.awt.Point;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.PriorityQueue;
import java.util.Set;
import java.util.TreeMap;
import java.util.stream.Collectors;

public final class AStarPathFinder {
    private static final double EPSILON = 0.000001;
    private static final double MIN_EDGE_COST = 0.000001;

    public PathResult findPath(PathQuery query) {
        Objects.requireNonNull(query);
        return findPath(new StaticSearchGraph(query.graph()), query.startNodeId(), query.targetNodeIds(), query.profile());
    }

    public PathResult findPath(NavGraph graph, int startNodeId, int targetNodeId, MovementProfile profile) {
        return findPath(PathQuery.toTarget(graph, startNodeId, targetNodeId, profile));
    }

    public PathResult findPath(NavGraph graph, Point start, Point target, MovementProfile profile) {
        Objects.requireNonNull(start);
        Objects.requireNonNull(target);
        return findPath(
                graph,
                new GeometryPoint(start.x, start.y),
                new GeometryPoint(target.x, target.y),
                profile);
    }

    public PathResult findPath(NavGraph graph, GeometryPoint start, GeometryPoint target, MovementProfile profile) {
        Objects.requireNonNull(graph);
        Objects.requireNonNull(start);
        Objects.requireNonNull(target);
        Objects.requireNonNull(profile);

        Optional<Projection> startProjection = projectToWalkableFoothold(graph, start);
        if (startProjection.isEmpty()) {
            return PathResult.unreachable("start point could not be projected to a walkable foothold");
        }
        Optional<Projection> targetProjection = projectToWalkableFoothold(graph, target);
        if (targetProjection.isEmpty()) {
            return PathResult.unreachable("target point could not be projected to a walkable foothold");
        }

        int tempStartId = graph.minNodeId() - 1;
        int tempTargetId = tempStartId - 1;
        Projection projectedStart = startProjection.orElseThrow();
        Projection projectedTarget = targetProjection.orElseThrow();
        OverlaySearchGraph overlay = new OverlaySearchGraph(graph);
        overlay.addNode(new NavNode(
                tempStartId,
                projectedStart.point().x(),
                projectedStart.point().y(),
                projectedStart.footholdId(),
                null,
                NavNodeKind.TEMP_START));
        overlay.addNode(new NavNode(
                tempTargetId,
                projectedTarget.point().x(),
                projectedTarget.point().y(),
                projectedTarget.footholdId(),
                null,
                NavNodeKind.TEMP_TARGET));

        connectProjection(overlay, tempStartId, projectedStart, profile);
        connectProjection(overlay, tempTargetId, projectedTarget, profile);
        if (projectedStart.footholdId() == projectedTarget.footholdId()) {
            double cost = edgeCost(projectedStart.point().distanceSquared(projectedTarget.point()), profile.walkPixelsPerSecond());
            overlay.addBidirectionalEdge(tempStartId, tempTargetId, NavEdgeType.TEMP_CONNECTOR, cost);
        }

        return findPath(overlay, tempStartId, Set.of(tempTargetId), profile);
    }

    private void connectProjection(
            OverlaySearchGraph overlay,
            int tempNodeId,
            Projection projection,
        MovementProfile profile) {
        NavNode tempNode = overlay.node(tempNodeId).orElseThrow();
        for (NavNode staticNode : projection.connectorNodes()) {
            double cost = edgeCost(tempNode.point().distanceSquared(staticNode.point()), profile.walkPixelsPerSecond());
            overlay.addBidirectionalEdge(tempNodeId, staticNode.id(), NavEdgeType.TEMP_CONNECTOR, cost);
        }
    }

    private Optional<Projection> projectToWalkableFoothold(NavGraph graph, GeometryPoint point) {
        Map<Integer, List<NavNode>> nodesByFoothold = graph.nodes().stream()
                .filter(node -> node.footholdId() != null)
                .filter(this::isProjectionNode)
                .collect(Collectors.groupingBy(
                        NavNode::footholdId,
                        TreeMap::new,
                        Collectors.collectingAndThen(Collectors.toList(), this::sortedByPosition)));

        Projection bestProjection = null;
        double bestDistanceSquared = Double.POSITIVE_INFINITY;
        for (Map.Entry<Integer, List<NavNode>> entry : nodesByFoothold.entrySet()) {
            List<NavNode> footholdNodes = entry.getValue();
            List<GeometryPoint> candidates = projectionCandidates(footholdNodes, point);
            for (GeometryPoint candidate : candidates) {
                double distanceSquared = candidate.distanceSquared(point);
                if (distanceSquared < bestDistanceSquared - EPSILON
                        || (Math.abs(distanceSquared - bestDistanceSquared) <= EPSILON
                        && isEarlierProjection(entry.getKey(), candidate, bestProjection))) {
                    bestDistanceSquared = distanceSquared;
                    bestProjection = new Projection(
                            entry.getKey(),
                            candidate,
                            connectorNodes(footholdNodes, candidate));
                }
            }
        }
        return Optional.ofNullable(bestProjection);
    }

    private boolean isProjectionNode(NavNode node) {
        return node.kind() == NavNodeKind.FOOTHOLD_ENDPOINT
                || node.kind() == NavNodeKind.FOOTHOLD_SAMPLE
                || node.kind() == NavNodeKind.DROP_LANDING;
    }

    private boolean isEarlierProjection(int footholdId, GeometryPoint point, Projection bestProjection) {
        if (bestProjection == null || footholdId != bestProjection.footholdId()) {
            return bestProjection == null || footholdId < bestProjection.footholdId();
        }
        if (Math.abs(point.x() - bestProjection.point().x()) > EPSILON) {
            return point.x() < bestProjection.point().x();
        }
        return point.y() < bestProjection.point().y();
    }

    private List<GeometryPoint> projectionCandidates(List<NavNode> footholdNodes, GeometryPoint point) {
        if (footholdNodes.isEmpty()) {
            return List.of();
        }
        if (footholdNodes.size() == 1) {
            return List.of(footholdNodes.get(0).point());
        }

        List<GeometryPoint> candidates = new ArrayList<>();
        for (int i = 0; i < footholdNodes.size() - 1; i++) {
            candidates.add(nearestPointOnSegment(footholdNodes.get(i), footholdNodes.get(i + 1), point));
        }
        return candidates;
    }

    private GeometryPoint nearestPointOnSegment(NavNode start, NavNode end, GeometryPoint point) {
        double dx = end.x() - start.x();
        double dy = end.y() - start.y();
        double lengthSquared = dx * dx + dy * dy;
        if (lengthSquared <= EPSILON) {
            return start.point();
        }

        double t = ((point.x() - start.x()) * dx + (point.y() - start.y()) * dy) / lengthSquared;
        double clamped = Math.max(0.0, Math.min(1.0, t));
        return new GeometryPoint(start.x() + clamped * dx, start.y() + clamped * dy);
    }

    private List<NavNode> connectorNodes(List<NavNode> footholdNodes, GeometryPoint projection) {
        Map<Integer, NavNode> connectors = new LinkedHashMap<>();
        NavNode lower = null;
        NavNode upper = null;
        NavNode closest = null;
        double closestDistanceSquared = Double.POSITIVE_INFINITY;

        for (NavNode node : footholdNodes) {
            if (node.x() <= projection.x() + EPSILON) {
                lower = node;
            }
            if (upper == null && node.x() >= projection.x() - EPSILON) {
                upper = node;
            }

            double distanceSquared = node.point().distanceSquared(projection);
            if (distanceSquared < closestDistanceSquared - EPSILON
                    || (Math.abs(distanceSquared - closestDistanceSquared) <= EPSILON
                    && closest != null
                    && node.id() < closest.id())) {
                closest = node;
                closestDistanceSquared = distanceSquared;
            }
        }

        addConnector(connectors, lower);
        addConnector(connectors, upper);
        addConnector(connectors, closest);
        if (connectors.isEmpty() && !footholdNodes.isEmpty()) {
            addConnector(connectors, footholdNodes.get(0));
        }
        return List.copyOf(connectors.values());
    }

    private void addConnector(Map<Integer, NavNode> connectors, NavNode node) {
        if (node != null) {
            connectors.putIfAbsent(node.id(), node);
        }
    }

    private List<NavNode> sortedByPosition(List<NavNode> nodes) {
        return nodes.stream()
                .sorted(Comparator
                        .comparingDouble(NavNode::x)
                        .thenComparingDouble(NavNode::y)
                        .thenComparingInt(NavNode::id))
                .toList();
    }

    private PathResult findPath(SearchGraph graph, int startNodeId, Set<Integer> targetNodeIds, MovementProfile profile) {
        Optional<NavNode> startNode = graph.node(startNodeId);
        if (startNode.isEmpty()) {
            return PathResult.unreachable("start node does not exist");
        }

        Set<Integer> reachableTargets = targetNodeIds.stream()
                .filter(targetNodeId -> graph.node(targetNodeId).isPresent())
                .collect(Collectors.toCollection(LinkedHashSet::new));
        if (reachableTargets.isEmpty()) {
            return PathResult.unreachable("target node does not exist");
        }
        if (reachableTargets.contains(startNodeId)) {
            return PathResult.reachable(0.0, List.of());
        }

        PriorityQueue<SearchState> openSet = new PriorityQueue<>(Comparator
                .comparingDouble(SearchState::estimatedTotalCost)
                .thenComparingDouble(SearchState::costFromStart)
                .thenComparingInt(SearchState::nodeId));
        Map<Integer, Double> costFromStart = new HashMap<>();
        Map<Integer, NavEdge> cameFrom = new HashMap<>();

        costFromStart.put(startNodeId, 0.0);
        openSet.add(new SearchState(startNodeId, 0.0, heuristic(graph, startNodeId, reachableTargets, profile)));

        while (!openSet.isEmpty()) {
            SearchState current = openSet.poll();
            double knownCost = costFromStart.getOrDefault(current.nodeId(), Double.POSITIVE_INFINITY);
            if (current.costFromStart() > knownCost + EPSILON) {
                continue;
            }
            if (reachableTargets.contains(current.nodeId())) {
                return reconstructPath(graph, startNodeId, current.nodeId(), knownCost, cameFrom);
            }

            for (NavEdge edge : graph.outgoingEdges(current.nodeId())) {
                double tentativeCost = knownCost + edge.cost();
                if (tentativeCost >= costFromStart.getOrDefault(edge.toNodeId(), Double.POSITIVE_INFINITY) - EPSILON) {
                    continue;
                }

                costFromStart.put(edge.toNodeId(), tentativeCost);
                cameFrom.put(edge.toNodeId(), edge);
                double estimatedTotalCost = tentativeCost + heuristic(graph, edge.toNodeId(), reachableTargets, profile);
                openSet.add(new SearchState(edge.toNodeId(), tentativeCost, estimatedTotalCost));
            }
        }

        return PathResult.unreachable("target cannot be reached from start");
    }

    private double heuristic(SearchGraph graph, int nodeId, Set<Integer> targetNodeIds, MovementProfile profile) {
        NavNode node = graph.node(nodeId).orElseThrow();
        double closestDistance = targetNodeIds.stream()
                .map(graph::node)
                .flatMap(Optional::stream)
                .mapToDouble(target -> node.distanceTo(target))
                .min()
                .orElse(0.0);
        return closestDistance / profile.fastestPixelsPerSecond();
    }

    private PathResult reconstructPath(
            SearchGraph graph,
            int startNodeId,
            int targetNodeId,
            double totalCost,
            Map<Integer, NavEdge> cameFrom) {
        List<NavEdge> edges = new ArrayList<>();
        int currentNodeId = targetNodeId;
        while (currentNodeId != startNodeId) {
            NavEdge edge = cameFrom.get(currentNodeId);
            if (edge == null) {
                return PathResult.unreachable("path reconstruction failed");
            }
            edges.add(edge);
            currentNodeId = edge.fromNodeId();
        }
        Collections.reverse(edges);

        List<PathStep> steps = new ArrayList<>();
        for (NavEdge edge : edges) {
            NavNode from = graph.node(edge.fromNodeId()).orElseThrow();
            NavNode to = graph.node(edge.toNodeId()).orElseThrow();
            if (!steps.isEmpty() && steps.get(steps.size() - 1).type() == edge.type()) {
                steps.set(steps.size() - 1, steps.get(steps.size() - 1).append(edge, to));
            } else {
                steps.add(PathStep.fromEdge(edge, from, to));
            }
        }
        return PathResult.reachable(totalCost, steps);
    }

    private static double edgeCost(double distanceSquared, double pixelsPerSecond) {
        return Math.max(MIN_EDGE_COST, Math.sqrt(distanceSquared) / pixelsPerSecond);
    }

    private record Projection(int footholdId, GeometryPoint point, List<NavNode> connectorNodes) {
        private Projection {
            connectorNodes = List.copyOf(connectorNodes);
        }
    }

    private record SearchState(int nodeId, double costFromStart, double estimatedTotalCost) {
    }

    private interface SearchGraph {
        Optional<NavNode> node(int nodeId);

        List<NavEdge> outgoingEdges(int nodeId);
    }

    private record StaticSearchGraph(NavGraph graph) implements SearchGraph {
        @Override
        public Optional<NavNode> node(int nodeId) {
            return graph.node(nodeId);
        }

        @Override
        public List<NavEdge> outgoingEdges(int nodeId) {
            return graph.outgoingEdges(nodeId);
        }
    }

    private static final class OverlaySearchGraph implements SearchGraph {
        private final Map<Integer, NavNode> nodesById = new LinkedHashMap<>();
        private final Map<Integer, List<NavEdge>> adjacency = new LinkedHashMap<>();

        private OverlaySearchGraph(NavGraph graph) {
            for (NavNode node : graph.nodes()) {
                addNode(node);
            }
            for (NavEdge edge : graph.edges()) {
                adjacency.computeIfAbsent(edge.fromNodeId(), ignored -> new ArrayList<>()).add(edge);
            }
        }

        private void addNode(NavNode node) {
            nodesById.put(node.id(), node);
            adjacency.computeIfAbsent(node.id(), ignored -> new ArrayList<>());
        }

        private void addBidirectionalEdge(int firstNodeId, int secondNodeId, NavEdgeType type, double cost) {
            addEdge(firstNodeId, secondNodeId, type, cost);
            addEdge(secondNodeId, firstNodeId, type, cost);
        }

        private void addEdge(int fromNodeId, int toNodeId, NavEdgeType type, double cost) {
            if (fromNodeId == toNodeId) {
                return;
            }
            adjacency.computeIfAbsent(fromNodeId, ignored -> new ArrayList<>())
                    .add(new NavEdge(fromNodeId, toNodeId, type, Math.max(MIN_EDGE_COST, cost)));
        }

        @Override
        public Optional<NavNode> node(int nodeId) {
            return Optional.ofNullable(nodesById.get(nodeId));
        }

        @Override
        public List<NavEdge> outgoingEdges(int nodeId) {
            return adjacency.getOrDefault(nodeId, List.of());
        }
    }
}
