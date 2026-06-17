package server.maps.nav;

import java.util.Objects;

public record NavEdge(
        int fromNodeId,
        int toNodeId,
        NavEdgeType type,
        double cost,
        Integer sourceGeometryId) {

    public NavEdge(int fromNodeId, int toNodeId, NavEdgeType type, double cost) {
        this(fromNodeId, toNodeId, type, cost, null);
    }

    public NavEdge {
        Objects.requireNonNull(type);
        if (!Double.isFinite(cost) || cost <= 0.0) {
            throw new IllegalArgumentException("edge cost must be positive and finite");
        }
    }
}
