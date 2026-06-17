package server.maps.nav;

import server.maps.geometry.GeometryPoint;

import java.util.Objects;

public record NavNode(
        int id,
        double x,
        double y,
        Integer footholdId,
        Integer climbableId,
        NavNodeKind kind) {

    public NavNode {
        Objects.requireNonNull(kind);
        if (!Double.isFinite(x) || !Double.isFinite(y)) {
            throw new IllegalArgumentException("node coordinates must be finite");
        }
    }

    public GeometryPoint point() {
        return new GeometryPoint(x, y);
    }

    public double distanceTo(NavNode other) {
        return Math.hypot(x - other.x, y - other.y);
    }
}
