package server.maps.geometry;

public record FootholdSegment(
        int id,
        int group,
        int category,
        int x1,
        int y1,
        int x2,
        int y2,
        int prev,
        int next) {

    public boolean isWall() {
        return x1 == x2;
    }

    public boolean isHorizontal() {
        return y1 == y2;
    }

    public boolean containsX(double x) {
        return x >= minX() && x <= maxX();
    }

    public boolean overlapsXRange(double left, double right) {
        double min = Math.min(left, right);
        double max = Math.max(left, right);
        return max >= minX() && min <= maxX();
    }

    public double yAt(double x) {
        if (isWall()) {
            throw new IllegalStateException("vertical foothold has no single y value at x");
        }
        if (!containsX(x)) {
            throw new IllegalArgumentException("x is outside foothold range");
        }

        double slope = (double) (y2 - y1) / (double) (x2 - x1);
        return y1 + slope * (x - x1);
    }

    public double minX() {
        return Math.min(x1, x2);
    }

    public double maxX() {
        return Math.max(x1, x2);
    }

    public double minY() {
        return Math.min(y1, y2);
    }

    public double maxY() {
        return Math.max(y1, y2);
    }

    public double length() {
        return Math.hypot(x2 - x1, y2 - y1);
    }

    public GeometryPoint pointAtX(double x) {
        return new GeometryPoint(x, yAt(x));
    }

    public GeometryPoint nearestPoint(double x, double y) {
        double dx = x2 - x1;
        double dy = y2 - y1;
        double lengthSquared = dx * dx + dy * dy;
        if (lengthSquared == 0) {
            return new GeometryPoint(x1, y1);
        }

        double t = ((x - x1) * dx + (y - y1) * dy) / lengthSquared;
        double clamped = Math.max(0.0, Math.min(1.0, t));
        return new GeometryPoint(x1 + clamped * dx, y1 + clamped * dy);
    }
}
