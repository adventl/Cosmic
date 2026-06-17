package server.maps.nav;

import java.util.Objects;
import java.util.Set;

public record PathQuery(
        NavGraph graph,
        int startNodeId,
        Set<Integer> targetNodeIds,
        MovementProfile profile) {

    public PathQuery {
        Objects.requireNonNull(graph);
        Objects.requireNonNull(targetNodeIds);
        Objects.requireNonNull(profile);
        if (targetNodeIds.isEmpty()) {
            throw new IllegalArgumentException("at least one target node is required");
        }
        targetNodeIds = Set.copyOf(targetNodeIds);
    }

    public static PathQuery toTarget(NavGraph graph, int startNodeId, int targetNodeId, MovementProfile profile) {
        return new PathQuery(graph, startNodeId, Set.of(targetNodeId), profile);
    }
}
