package server.maps.nav;

import org.junit.jupiter.api.Test;
import server.maps.geometry.ClimbableSegment;
import server.maps.geometry.FootholdCluster;
import server.maps.geometry.FootholdSegment;
import server.maps.geometry.MapGeometry;
import server.maps.geometry.MapGeometryBounds;
import server.maps.geometry.MapGeometryParser;

import java.awt.Point;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class MapNavGraphBuilderTest {
    private static final int HENESYS_HUNTING_GROUND_1 = 104040000;

    @Test
    void singleFootholdProducesOrderedNodesAndBidirectionalWalkEdges() {
        FootholdSegment foothold = new FootholdSegment(1, 0, 0, 0, 0, 100, 0, 0, 0);
        NavGraph graph = new MapNavGraphBuilder().build(geometry(List.of(foothold), List.of()), testProfile(50.0));

        List<NavNode> footholdNodes = footholdNodes(graph, 1);

        assertEquals(List.of(0.0, 50.0, 100.0), footholdNodes.stream().map(NavNode::x).toList());
        assertEquals(4, graph.edgeCount(NavEdgeType.WALK));
        assertTrue(hasEdge(graph, footholdNodes.get(0).id(), footholdNodes.get(1).id(), NavEdgeType.WALK));
        assertTrue(hasEdge(graph, footholdNodes.get(1).id(), footholdNodes.get(0).id(), NavEdgeType.WALK));
        assertTrue(graph.edges().stream().allMatch(edge -> edge.cost() > 0.0));
    }

    @Test
    void adjacentFootholdLinksConnectNearestNodesWithPositiveCosts() {
        FootholdSegment first = new FootholdSegment(1, 0, 0, 0, 0, 50, 0, 0, 2);
        FootholdSegment second = new FootholdSegment(2, 0, 0, 50, 0, 100, 0, 1, 0);
        NavGraph graph = new MapNavGraphBuilder().build(geometry(List.of(first, second), List.of()), testProfile(100.0));

        NavNode firstRight = nodeAt(graph, 1, 50.0);
        NavNode secondLeft = nodeAt(graph, 2, 50.0);

        assertTrue(hasEdge(graph, firstRight.id(), secondLeft.id(), NavEdgeType.WALK));
        assertTrue(hasEdge(graph, secondLeft.id(), firstRight.id(), NavEdgeType.WALK));
        assertTrue(graph.outgoingEdges(firstRight.id()).stream()
                .filter(edge -> edge.toNodeId() == secondLeft.id())
                .allMatch(edge -> edge.cost() > 0.0));
    }

    @Test
    void climbableAttachesOnlyWhenEndpointsAreWithinTolerance() {
        FootholdSegment top = new FootholdSegment(1, 0, 0, 0, 0, 100, 0, 0, 0);
        FootholdSegment bottom = new FootholdSegment(2, 0, 0, 0, 100, 100, 100, 0, 0);
        ClimbableSegment attached = new ClimbableSegment(1, 50, 0, 100, 1, 1, 0);
        ClimbableSegment detached = new ClimbableSegment(2, 250, 0, 100, 1, 1, 0);

        NavGraph graph = new MapNavGraphBuilder().build(
                geometry(List.of(top, bottom), List.of(attached, detached)),
                testProfile(100.0));

        NavNode attachedTop = climbNode(graph, 1, NavNodeKind.CLIMB_TOP);
        NavNode attachedBottom = climbNode(graph, 1, NavNodeKind.CLIMB_BOTTOM);
        NavNode detachedTop = climbNode(graph, 2, NavNodeKind.CLIMB_TOP);
        NavNode detachedBottom = climbNode(graph, 2, NavNodeKind.CLIMB_BOTTOM);

        assertTrue(hasEdge(graph, attachedTop.id(), attachedBottom.id(), NavEdgeType.CLIMB));
        assertTrue(hasOutgoingType(graph, attachedTop.id(), NavEdgeType.WALK));
        assertTrue(hasOutgoingType(graph, attachedBottom.id(), NavEdgeType.WALK));
        assertFalse(hasOutgoingType(graph, detachedTop.id(), NavEdgeType.WALK));
        assertFalse(hasOutgoingType(graph, detachedBottom.id(), NavEdgeType.WALK));
    }

    @Test
    void dropEdgesAreOneWayAndLandOnFirstLowerFoothold() {
        FootholdSegment upper = new FootholdSegment(1, 0, 0, 0, 0, 100, 0, 0, 0);
        FootholdSegment middle = new FootholdSegment(2, 0, 0, 0, 100, 100, 100, 0, 0);
        FootholdSegment lower = new FootholdSegment(3, 0, 0, 0, 200, 100, 200, 0, 0);
        NavGraph graph = new MapNavGraphBuilder().build(
                geometry(List.of(upper, middle, lower), List.of()),
                testProfile(50.0));

        NavNode upperSample = nodeAt(graph, 1, 50.0);
        NavEdge drop = graph.outgoingEdges(upperSample.id()).stream()
                .filter(edge -> edge.type() == NavEdgeType.DROP)
                .findFirst()
                .orElseThrow();
        NavNode landing = graph.requireNode(drop.toNodeId());

        assertEquals(2, landing.footholdId());
        assertFalse(hasEdge(graph, landing.id(), upperSample.id(), NavEdgeType.DROP));
    }

    @Test
    void conservativeJumpGenerationAcceptsSmallGapAndRejectsExtremeGap() {
        FootholdSegment first = new FootholdSegment(1, 0, 0, 0, 0, 50, 0, 0, 0);
        FootholdSegment second = new FootholdSegment(2, 0, 0, 90, 0, 140, 0, 0, 0);
        FootholdSegment far = new FootholdSegment(3, 0, 0, 500, 0, 550, 0, 0, 0);
        NavGraph graph = new MapNavGraphBuilder().build(
                geometry(List.of(first, second, far), List.of()),
                testProfile(100.0));

        NavNode firstRight = nodeAt(graph, 1, 50.0);
        NavNode secondLeft = nodeAt(graph, 2, 90.0);

        assertTrue(hasEdge(graph, firstRight.id(), secondLeft.id(), NavEdgeType.JUMP));
        assertFalse(graph.edges().stream()
                .filter(edge -> edge.type() == NavEdgeType.JUMP)
                .anyMatch(edge -> connectsFootholds(graph, edge, 1, 3)));
    }

    @Test
    void buildsWzBackedGraphAndFindsTypedSamePlatformPath() {
        MapGeometry geometry = new MapGeometryParser().parse(HENESYS_HUNTING_GROUND_1);
        MovementProfile profile = MovementProfile.basicWalkerClimberJumper();
        NavGraph graph = new MapNavGraphBuilder().build(geometry, profile);

        assertFalse(graph.nodes().isEmpty());
        assertTrue(graph.edgeCount(NavEdgeType.WALK) > 0);
        assertTrue(graph.edgeCount(NavEdgeType.DROP) > 0);
        assertTrue(graph.edgeCount(NavEdgeType.JUMP) >= 0);
        assertTrue(graph.edges().stream().allMatch(edge ->
                graph.node(edge.fromNodeId()).isPresent()
                        && graph.node(edge.toNodeId()).isPresent()
                        && edge.cost() > 0.0));

        FootholdSegment foothold = geometry.walkableFootholds().stream()
                .filter(candidate -> candidate.maxX() - candidate.minX() > 40.0)
                .max(Comparator.comparingDouble(FootholdSegment::length))
                .orElseThrow();
        double startX = foothold.minX() + 10.0;
        double targetX = foothold.maxX() - 10.0;
        PathResult path = new AStarPathFinder().findPath(
                graph,
                new Point((int) Math.round(startX), (int) Math.round(foothold.yAt(startX))),
                new Point((int) Math.round(targetX), (int) Math.round(foothold.yAt(targetX))),
                profile);

        assertTrue(path.reachable(), path.failureReason());
        assertFalse(path.steps().isEmpty());
        assertTrue(path.steps().stream().allMatch(step -> step.type() != null));

        PathResult missingTarget = new AStarPathFinder().findPath(
                graph,
                graph.nodes().get(0).id(),
                graph.maxNodeId() + 100_000,
                profile);
        assertFalse(missingTarget.reachable());
        assertNotNull(missingTarget.failureReason());
    }

    private static MapGeometry geometry(List<FootholdSegment> footholds, List<ClimbableSegment> climbables) {
        return new MapGeometry(
                1,
                1,
                MapGeometryBounds.fromFootholds(footholds),
                footholds,
                climbables,
                FootholdCluster.buildClusters(footholds));
    }

    private static MovementProfile testProfile(double sampleInterval) {
        return new MovementProfile(
                100.0,
                50.0,
                120.0,
                80.0,
                150.0,
                0.5,
                0.25,
                5.0,
                5.0,
                sampleInterval);
    }

    private static List<NavNode> footholdNodes(NavGraph graph, int footholdId) {
        return graph.nodes().stream()
                .filter(node -> Objects.equals(node.footholdId(), footholdId))
                .sorted(Comparator
                        .comparingDouble(NavNode::x)
                        .thenComparingDouble(NavNode::y)
                        .thenComparingInt(NavNode::id))
                .toList();
    }

    private static NavNode nodeAt(NavGraph graph, int footholdId, double x) {
        return footholdNodes(graph, footholdId).stream()
                .filter(node -> Math.abs(node.x() - x) < 0.000001)
                .findFirst()
                .orElseThrow();
    }

    private static NavNode climbNode(NavGraph graph, int climbableId, NavNodeKind kind) {
        return graph.nodes().stream()
                .filter(node -> Objects.equals(node.climbableId(), climbableId))
                .filter(node -> node.kind() == kind)
                .findFirst()
                .orElseThrow();
    }

    private static boolean hasEdge(NavGraph graph, int fromNodeId, int toNodeId, NavEdgeType type) {
        return graph.outgoingEdges(fromNodeId).stream()
                .anyMatch(edge -> edge.toNodeId() == toNodeId && edge.type() == type);
    }

    private static boolean hasOutgoingType(NavGraph graph, int fromNodeId, NavEdgeType type) {
        return graph.outgoingEdges(fromNodeId).stream().anyMatch(edge -> edge.type() == type);
    }

    private static boolean connectsFootholds(NavGraph graph, NavEdge edge, int firstFootholdId, int secondFootholdId) {
        NavNode from = graph.requireNode(edge.fromNodeId());
        NavNode to = graph.requireNode(edge.toNodeId());
        return (Objects.equals(from.footholdId(), firstFootholdId)
                && Objects.equals(to.footholdId(), secondFootholdId)
                || Objects.equals(from.footholdId(), secondFootholdId)
                && Objects.equals(to.footholdId(), firstFootholdId));
    }
}
