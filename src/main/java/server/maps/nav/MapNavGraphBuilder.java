package server.maps.nav;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import server.maps.geometry.ClimbableSegment;
import server.maps.geometry.FootholdSegment;
import server.maps.geometry.GeometryPoint;
import server.maps.geometry.MapGeometry;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;

public final class MapNavGraphBuilder {
    private static final Logger log = LoggerFactory.getLogger(MapNavGraphBuilder.class);
    private static final double EPSILON = 0.000001;
    private static final double DROP_RAY_START_OFFSET = 1.0;
    private static final double MIN_EDGE_COST = 0.000001;

    public NavGraph build(MapGeometry geometry) {
        return build(geometry, MovementProfile.basicWalkerClimberJumper());
    }

    public NavGraph build(MapGeometry geometry, MovementProfile profile) {
        Objects.requireNonNull(geometry);
        Objects.requireNonNull(profile);

        Assembly assembly = new Assembly();
        generateFootholdNodes(geometry, profile, assembly);
        generateClimbNodesAndEdges(geometry, profile, assembly);
        generateDropEdges(geometry, profile, assembly);
        generateWalkEdges(profile, assembly);
        generateLinkedFootholdEdges(geometry, profile, assembly);
        generateJumpEdges(geometry, profile, assembly);
        return assembly.toGraph();
    }

    private void generateFootholdNodes(MapGeometry geometry, MovementProfile profile, Assembly assembly) {
        for (FootholdSegment foothold : geometry.walkableFootholds()) {
            assembly.addFootholdNode(foothold, foothold.x1(), foothold.y1(), NavNodeKind.FOOTHOLD_ENDPOINT);
            assembly.addFootholdNode(foothold, foothold.x2(), foothold.y2(), NavNodeKind.FOOTHOLD_ENDPOINT);

            for (double x = foothold.minX() + profile.footholdSampleInterval();
                    x < foothold.maxX() - EPSILON;
                    x += profile.footholdSampleInterval()) {
                GeometryPoint point = foothold.pointAtX(x);
                assembly.addFootholdNode(foothold, point.x(), point.y(), NavNodeKind.FOOTHOLD_SAMPLE);
            }
        }
    }

    private void generateClimbNodesAndEdges(MapGeometry geometry, MovementProfile profile, Assembly assembly) {
        for (ClimbableSegment climbable : geometry.climbables()) {
            int topNodeId = assembly.addNode(
                    climbable.x(),
                    climbable.topY(),
                    null,
                    climbable.id(),
                    NavNodeKind.CLIMB_TOP);
            int bottomNodeId = assembly.addNode(
                    climbable.x(),
                    climbable.bottomY(),
                    null,
                    climbable.id(),
                    NavNodeKind.CLIMB_BOTTOM);

            double climbCost = edgeCost(climbable.height(), profile.climbPixelsPerSecond());
            assembly.addBidirectionalEdge(topNodeId, bottomNodeId, NavEdgeType.CLIMB, climbCost, climbable.id());

            attachClimbNode(geometry, profile, assembly, climbable, topNodeId, "top");
            attachClimbNode(geometry, profile, assembly, climbable, bottomNodeId, "bottom");
        }
    }

    private void attachClimbNode(
            MapGeometry geometry,
            MovementProfile profile,
            Assembly assembly,
            ClimbableSegment climbable,
            int climbNodeId,
            String endpointName) {
        NavNode climbNode = assembly.node(climbNodeId);
        Optional<AttachmentPoint> attachment = nearestAttachmentPoint(geometry, profile, climbNode.x(), climbNode.y());
        if (attachment.isEmpty()) {
            log.debug("Climbable {} {} endpoint at ({}, {}) did not attach to a foothold",
                    climbable.id(), endpointName, climbNode.x(), climbNode.y());
            return;
        }

        AttachmentPoint point = attachment.orElseThrow();
        int footholdNodeId = assembly.addFootholdNode(
                point.foothold(),
                point.point().x(),
                point.point().y(),
                NavNodeKind.FOOTHOLD_SAMPLE);
        double cost = edgeCost(climbNode.distanceTo(assembly.node(footholdNodeId)), profile.walkPixelsPerSecond());
        assembly.addBidirectionalEdge(climbNodeId, footholdNodeId, NavEdgeType.WALK, cost, point.foothold().id());
    }

    private Optional<AttachmentPoint> nearestAttachmentPoint(
            MapGeometry geometry,
            MovementProfile profile,
            double x,
            double y) {
        AttachmentPoint best = null;
        for (FootholdSegment foothold : geometry.walkableFootholds()) {
            GeometryPoint point = foothold.nearestPoint(x, y);
            if (Math.abs(point.x() - x) > profile.attachToleranceX()
                    || Math.abs(point.y() - y) > profile.attachToleranceY()) {
                continue;
            }

            AttachmentPoint candidate = new AttachmentPoint(foothold, point, point.distanceSquared(new GeometryPoint(x, y)));
            if (best == null
                    || candidate.distanceSquared() < best.distanceSquared() - EPSILON
                    || (Math.abs(candidate.distanceSquared() - best.distanceSquared()) <= EPSILON
                    && candidate.foothold().id() < best.foothold().id())) {
                best = candidate;
            }
        }
        return Optional.ofNullable(best);
    }

    private void generateDropEdges(MapGeometry geometry, MovementProfile profile, Assembly assembly) {
        List<NavNode> dropSources = assembly.nodes().stream()
                .filter(node -> node.footholdId() != null)
                .filter(node -> node.kind() == NavNodeKind.FOOTHOLD_ENDPOINT
                        || node.kind() == NavNodeKind.FOOTHOLD_SAMPLE)
                .toList();

        for (NavNode source : dropSources) {
            Optional<FootholdSegment> landingFoothold = geometry.raycastDown(source.x(), source.y() + DROP_RAY_START_OFFSET)
                    .filter(foothold -> foothold.id() != source.footholdId());
            if (landingFoothold.isEmpty()) {
                continue;
            }

            FootholdSegment landing = landingFoothold.orElseThrow();
            GeometryPoint landingPoint = landing.pointAtX(source.x());
            int landingNodeId = assembly.addFootholdNode(
                    landing,
                    landingPoint.x(),
                    landingPoint.y(),
                    NavNodeKind.DROP_LANDING);
            if (landingNodeId == source.id()) {
                continue;
            }

            double verticalDistance = Math.max(0.0, landingPoint.y() - source.y());
            double cost = profile.dropPenalty() + edgeCost(verticalDistance, profile.walkPixelsPerSecond());
            assembly.addEdge(source.id(), landingNodeId, NavEdgeType.DROP, cost, source.footholdId());
        }
    }

    private void generateWalkEdges(MovementProfile profile, Assembly assembly) {
        for (Map.Entry<Integer, List<Integer>> entry : assembly.footholdNodeIds().entrySet()) {
            List<NavNode> footholdNodes = assembly.footholdNodes(entry.getKey());
            for (int i = 0; i < footholdNodes.size() - 1; i++) {
                NavNode left = footholdNodes.get(i);
                NavNode right = footholdNodes.get(i + 1);
                double cost = edgeCost(left.distanceTo(right), profile.walkPixelsPerSecond());
                assembly.addBidirectionalEdge(left.id(), right.id(), NavEdgeType.WALK, cost, entry.getKey());
            }
        }
    }

    private void generateLinkedFootholdEdges(MapGeometry geometry, MovementProfile profile, Assembly assembly) {
        for (FootholdSegment foothold : geometry.walkableFootholds()) {
            connectLinkedFoothold(geometry, profile, assembly, foothold, foothold.prev());
            connectLinkedFoothold(geometry, profile, assembly, foothold, foothold.next());
        }
    }

    private void connectLinkedFoothold(
            MapGeometry geometry,
            MovementProfile profile,
            Assembly assembly,
            FootholdSegment source,
            int targetFootholdId) {
        if (targetFootholdId == 0 || targetFootholdId == source.id()) {
            return;
        }

        Optional<FootholdSegment> target = geometry.footholdById(targetFootholdId)
                .filter(foothold -> !foothold.isWall());
        if (target.isEmpty()) {
            return;
        }

        Optional<NodePair> closestPair = closestPair(
                assembly.footholdNodes(source.id()),
                assembly.footholdNodes(targetFootholdId));
        if (closestPair.isEmpty()) {
            return;
        }

        NodePair pair = closestPair.orElseThrow();
        double dx = Math.abs(pair.from().x() - pair.to().x());
        double dy = Math.abs(pair.from().y() - pair.to().y());
        if (dx > profile.attachToleranceX() || dy > profile.attachToleranceY()) {
            log.debug("Foothold {} link to {} was too far to connect: dx={}, dy={}",
                    source.id(), targetFootholdId, dx, dy);
            return;
        }

        double cost = edgeCost(pair.from().distanceTo(pair.to()), profile.walkPixelsPerSecond());
        assembly.addBidirectionalEdge(pair.from().id(), pair.to().id(), NavEdgeType.WALK, cost, source.id());
    }

    private Optional<NodePair> closestPair(List<NavNode> fromNodes, List<NavNode> toNodes) {
        NodePair best = null;
        double bestDistanceSquared = Double.POSITIVE_INFINITY;
        for (NavNode from : fromNodes) {
            for (NavNode to : toNodes) {
                double distanceSquared = from.point().distanceSquared(to.point());
                if (distanceSquared < bestDistanceSquared - EPSILON
                        || (Math.abs(distanceSquared - bestDistanceSquared) <= EPSILON
                        && isEarlierPair(from, to, best))) {
                    best = new NodePair(from, to);
                    bestDistanceSquared = distanceSquared;
                }
            }
        }
        return Optional.ofNullable(best);
    }

    private boolean isEarlierPair(NavNode from, NavNode to, NodePair best) {
        if (best == null) {
            return true;
        }
        if (from.id() != best.from().id()) {
            return from.id() < best.from().id();
        }
        return to.id() < best.to().id();
    }

    private void generateJumpEdges(MapGeometry geometry, MovementProfile profile, Assembly assembly) {
        List<NavNode> candidates = assembly.nodes().stream()
                .filter(this::isJumpCandidate)
                .toList();

        for (NavNode from : candidates) {
            for (NavNode to : candidates) {
                if (from.id() == to.id() || !isWithinConservativeJumpRange(profile, from, to)) {
                    continue;
                }
                if (wallBlocksHorizontalSpan(geometry, from, to)) {
                    continue;
                }

                double cost = profile.jumpPenalty() + edgeCost(from.distanceTo(to), profile.walkPixelsPerSecond());
                assembly.addEdge(from.id(), to.id(), NavEdgeType.JUMP, cost, null);
            }
        }
    }

    private boolean isJumpCandidate(NavNode node) {
        return switch (node.kind()) {
            case FOOTHOLD_ENDPOINT, FOOTHOLD_SAMPLE, CLIMB_TOP, CLIMB_BOTTOM, DROP_LANDING -> true;
            case TEMP_START, TEMP_TARGET -> false;
        };
    }

    private boolean isWithinConservativeJumpRange(MovementProfile profile, NavNode from, NavNode to) {
        double horizontalDelta = Math.abs(from.x() - to.x());
        double upwardDelta = Math.max(0.0, from.y() - to.y());
        double downwardDelta = Math.max(0.0, to.y() - from.y());
        if (horizontalDelta > profile.jumpMaxHorizontal()
                || upwardDelta > profile.jumpMaxUp()
                || downwardDelta > profile.jumpMaxDown()) {
            return false;
        }
        if (from.distanceTo(to) < 1.0) {
            return false;
        }
        return from.footholdId() == null
                || to.footholdId() == null
                || !from.footholdId().equals(to.footholdId());
    }

    private boolean wallBlocksHorizontalSpan(MapGeometry geometry, NavNode from, NavNode to) {
        double minX = Math.min(from.x(), to.x());
        double maxX = Math.max(from.x(), to.x());
        double minY = Math.min(from.y(), to.y());
        double maxY = Math.max(from.y(), to.y());

        for (FootholdSegment foothold : geometry.footholds()) {
            if (!foothold.isWall()) {
                continue;
            }
            double wallX = foothold.x1();
            if (wallX <= minX + EPSILON || wallX >= maxX - EPSILON) {
                continue;
            }
            if (foothold.maxY() >= minY && foothold.minY() <= maxY) {
                return true;
            }
        }
        return false;
    }

    private static double edgeCost(double distance, double pixelsPerSecond) {
        return Math.max(MIN_EDGE_COST, distance / pixelsPerSecond);
    }

    private record AttachmentPoint(FootholdSegment foothold, GeometryPoint point, double distanceSquared) {
    }

    private record NodePair(NavNode from, NavNode to) {
    }

    private record EdgeKey(int fromNodeId, int toNodeId, NavEdgeType type) {
    }

    private static final class Assembly {
        private final List<NavNode> nodes = new ArrayList<>();
        private final List<NavEdge> edges = new ArrayList<>();
        private final Map<Integer, NavNode> nodesById = new HashMap<>();
        private final Map<Integer, List<Integer>> footholdNodeIds = new TreeMap<>();
        private final Set<EdgeKey> edgeKeys = new HashSet<>();
        private int nextNodeId = 1;

        private Assembly() {
        }

        private int addNode(double x, double y, Integer footholdId, Integer climbableId, NavNodeKind kind) {
            NavNode node = new NavNode(nextNodeId++, x, y, footholdId, climbableId, kind);
            nodes.add(node);
            nodesById.put(node.id(), node);
            if (footholdId != null) {
                footholdNodeIds.computeIfAbsent(footholdId, ignored -> new ArrayList<>()).add(node.id());
            }
            return node.id();
        }

        private int addFootholdNode(FootholdSegment foothold, double x, double y, NavNodeKind kind) {
            for (int nodeId : footholdNodeIds.getOrDefault(foothold.id(), List.of())) {
                NavNode existing = node(nodeId);
                if (Math.abs(existing.x() - x) <= EPSILON && Math.abs(existing.y() - y) <= EPSILON) {
                    return existing.id();
                }
            }
            return addNode(x, y, foothold.id(), null, kind);
        }

        private void addBidirectionalEdge(
                int firstNodeId,
                int secondNodeId,
                NavEdgeType type,
                double cost,
                Integer sourceGeometryId) {
            addEdge(firstNodeId, secondNodeId, type, cost, sourceGeometryId);
            addEdge(secondNodeId, firstNodeId, type, cost, sourceGeometryId);
        }

        private void addEdge(
                int fromNodeId,
                int toNodeId,
                NavEdgeType type,
                double cost,
                Integer sourceGeometryId) {
            if (fromNodeId == toNodeId) {
                return;
            }
            EdgeKey key = new EdgeKey(fromNodeId, toNodeId, type);
            if (!edgeKeys.add(key)) {
                return;
            }
            edges.add(new NavEdge(fromNodeId, toNodeId, type, Math.max(MIN_EDGE_COST, cost), sourceGeometryId));
        }

        private NavNode node(int nodeId) {
            NavNode node = nodesById.get(nodeId);
            if (node == null) {
                throw new IllegalArgumentException("unknown node " + nodeId);
            }
            return node;
        }

        private List<NavNode> nodes() {
            return nodes;
        }

        private Map<Integer, List<Integer>> footholdNodeIds() {
            return footholdNodeIds;
        }

        private List<NavNode> footholdNodes(int footholdId) {
            return footholdNodeIds.getOrDefault(footholdId, List.of()).stream()
                    .map(this::node)
                    .sorted(Comparator
                            .comparingDouble(NavNode::x)
                            .thenComparingDouble(NavNode::y)
                            .thenComparingInt(NavNode::id))
                    .toList();
        }

        private NavGraph toGraph() {
            nodes.sort(Comparator.comparingInt(NavNode::id));
            edges.sort(Comparator
                    .comparingInt(NavEdge::fromNodeId)
                    .thenComparing((NavEdge edge) -> edge.type().ordinal())
                    .thenComparingInt(NavEdge::toNodeId));
            return new NavGraph(nodes, edges);
        }
    }
}
