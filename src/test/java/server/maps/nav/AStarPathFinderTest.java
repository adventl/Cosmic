package server.maps.nav;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AStarPathFinderTest {

    @Test
    void returnsCheapestPathAcrossCompetingRoutes() {
        NavGraph graph = new NavGraph(
                List.of(
                        node(1, 0, 0),
                        node(2, 10, 0),
                        node(3, 0, 10),
                        node(4, 10, 10)),
                List.of(
                        new NavEdge(1, 2, NavEdgeType.WALK, 10.0),
                        new NavEdge(2, 4, NavEdgeType.WALK, 10.0),
                        new NavEdge(1, 3, NavEdgeType.WALK, 1.0),
                        new NavEdge(3, 4, NavEdgeType.WALK, 1.0)));

        PathResult result = new AStarPathFinder().findPath(graph, 1, 4, profile());

        assertTrue(result.reachable(), result.failureReason());
        assertEquals(2.0, result.totalCost(), 0.000001);
        assertEquals(1, result.steps().size());
        assertEquals(List.of(1, 3, 4), result.steps().get(0).nodeIds());
    }

    @Test
    void returnsStructuredUnreachableResultWhenTargetCannotBeReached() {
        NavGraph graph = new NavGraph(
                List.of(node(1, 0, 0), node(2, 10, 0), node(3, 100, 0)),
                List.of(new NavEdge(1, 2, NavEdgeType.WALK, 1.0)));

        PathResult result = new AStarPathFinder().findPath(graph, 1, 3, profile());

        assertFalse(result.reachable());
        assertTrue(Double.isInfinite(result.totalCost()));
        assertTrue(result.steps().isEmpty());
        assertNotNull(result.failureReason());
    }

    private static NavNode node(int id, double x, double y) {
        return new NavNode(id, x, y, id, null, NavNodeKind.FOOTHOLD_SAMPLE);
    }

    private static MovementProfile profile() {
        return MovementProfile.basicWalkerClimberJumper();
    }
}
