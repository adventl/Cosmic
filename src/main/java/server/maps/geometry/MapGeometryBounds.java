package server.maps.geometry;

import java.util.Collection;
import java.util.Objects;

public record MapGeometryBounds(int left, int top, int right, int bottom) {
    public MapGeometryBounds {
        if (right < left) {
            throw new IllegalArgumentException("right must be greater than or equal to left");
        }
        if (bottom < top) {
            throw new IllegalArgumentException("bottom must be greater than or equal to top");
        }
    }

    public static MapGeometryBounds empty() {
        return new MapGeometryBounds(0, 0, 0, 0);
    }

    public static MapGeometryBounds fromFootholds(Collection<FootholdSegment> footholds) {
        Objects.requireNonNull(footholds);
        if (footholds.isEmpty()) {
            return empty();
        }

        double left = Double.POSITIVE_INFINITY;
        double top = Double.POSITIVE_INFINITY;
        double right = Double.NEGATIVE_INFINITY;
        double bottom = Double.NEGATIVE_INFINITY;

        for (FootholdSegment foothold : footholds) {
            left = Math.min(left, foothold.minX());
            top = Math.min(top, foothold.minY());
            right = Math.max(right, foothold.maxX());
            bottom = Math.max(bottom, foothold.maxY());
        }

        return new MapGeometryBounds(
                (int) Math.floor(left),
                (int) Math.floor(top),
                (int) Math.ceil(right),
                (int) Math.ceil(bottom));
    }

    public int width() {
        return right - left;
    }

    public int height() {
        return bottom - top;
    }

    public boolean isEmpty() {
        return width() == 0 || height() == 0;
    }

    public boolean contains(double x, double y) {
        return x >= left && x <= right && y >= top && y <= bottom;
    }
}
