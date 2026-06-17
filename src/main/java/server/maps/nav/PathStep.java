package server.maps.nav;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

public record PathStep(
        NavEdgeType type,
        int fromNodeId,
        int toNodeId,
        double startX,
        double startY,
        double endX,
        double endY,
        double cost,
        List<Integer> nodeIds) {

    public PathStep {
        Objects.requireNonNull(type);
        nodeIds = List.copyOf(nodeIds);
        if (!Double.isFinite(cost) || cost <= 0.0) {
            throw new IllegalArgumentException("step cost must be positive and finite");
        }
    }

    static PathStep fromEdge(NavEdge edge, NavNode from, NavNode to) {
        return new PathStep(
                edge.type(),
                edge.fromNodeId(),
                edge.toNodeId(),
                from.x(),
                from.y(),
                to.x(),
                to.y(),
                edge.cost(),
                List.of(edge.fromNodeId(), edge.toNodeId()));
    }

    PathStep append(NavEdge edge, NavNode to) {
        List<Integer> appendedNodeIds = new ArrayList<>(nodeIds);
        appendedNodeIds.add(edge.toNodeId());
        return new PathStep(
                type,
                fromNodeId,
                edge.toNodeId(),
                startX,
                startY,
                to.x(),
                to.y(),
                cost + edge.cost(),
                appendedNodeIds);
    }
}
