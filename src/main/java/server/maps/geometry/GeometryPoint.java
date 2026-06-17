package server.maps.geometry;

public record GeometryPoint(double x, double y) {
    public double distanceSquared(GeometryPoint other) {
        double dx = x - other.x;
        double dy = y - other.y;
        return dx * dx + dy * dy;
    }
}
