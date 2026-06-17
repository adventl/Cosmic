package server.maps.nav;

import org.junit.jupiter.api.Test;
import server.maps.geometry.ClimbableSegment;
import server.maps.geometry.FootholdCluster;
import server.maps.geometry.FootholdSegment;
import server.maps.geometry.GeometryPoint;
import server.maps.geometry.MapGeometry;
import server.maps.geometry.MapGeometryBounds;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PathProjectionTest {

    @Test
    void pointQueryUsesTemporaryOverlayWithoutMutatingStaticGraph() {
        FootholdSegment foothold = new FootholdSegment(1, 0, 0, 0, 0, 100, 0, 0, 0);
        NavGraph graph = new MapNavGraphBuilder().build(geometry(List.of(foothold)), profile());
        int originalNodeCount = graph.nodes().size();
        int originalEdgeCount = graph.edges().size();

        PathResult result = new AStarPathFinder().findPath(
                graph,
                new GeometryPoint(10, -20),
                new GeometryPoint(90, -20),
                profile());

        assertTrue(result.reachable(), result.failureReason());
        assertFalse(result.steps().isEmpty());
        assertTrue(result.steps().stream().anyMatch(step -> step.type() == NavEdgeType.TEMP_CONNECTOR));
        assertEquals(originalNodeCount, graph.nodes().size());
        assertEquals(originalEdgeCount, graph.edges().size());
        assertFalse(graph.nodes().stream().anyMatch(node ->
                node.kind() == NavNodeKind.TEMP_START || node.kind() == NavNodeKind.TEMP_TARGET));
    }

    @Test
    void pointQueryFailsCleanlyAcrossDisconnectedComponents() {
        FootholdSegment first = new FootholdSegment(1, 0, 0, 0, 0, 100, 0, 0, 0);
        FootholdSegment second = new FootholdSegment(2, 0, 0, 1000, 0, 1100, 0, 0, 0);
        NavGraph graph = new MapNavGraphBuilder().build(geometry(List.of(first, second)), profile());

        PathResult result = new AStarPathFinder().findPath(
                graph,
                new GeometryPoint(10, 0),
                new GeometryPoint(1010, 0),
                profile());

        assertFalse(result.reachable());
        assertTrue(result.steps().isEmpty());
        assertNotNull(result.failureReason());
    }

    private static MapGeometry geometry(List<FootholdSegment> footholds) {
        return new MapGeometry(
                1,
                1,
                MapGeometryBounds.fromFootholds(footholds),
                footholds,
                List.<ClimbableSegment>of(),
                FootholdCluster.buildClusters(footholds));
    }

    private static MovementProfile profile() {
        return new MovementProfile(
                100.0,
                50.0,
                20.0,
                20.0,
                20.0,
                0.5,
                0.25,
                5.0,
                5.0,
                50.0);
    }
}
