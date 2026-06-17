package server.maps.geometry;

public record ClimbableSegment(int id, int x, int y1, int y2, int l, int uf, int page) {
    public int topY() {
        return Math.min(y1, y2);
    }

    public int bottomY() {
        return Math.max(y1, y2);
    }

    public double height() {
        return bottomY() - topY();
    }

    public boolean containsY(double y) {
        return y >= topY() && y <= bottomY();
    }
}
