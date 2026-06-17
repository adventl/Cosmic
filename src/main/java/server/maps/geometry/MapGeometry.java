package server.maps.geometry;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

public final class MapGeometry {
    private final int requestedMapId;
    private final int sourceMapId;
    private final MapGeometryBounds bounds;
    private final List<FootholdSegment> footholds;
    private final List<FootholdSegment> walkableFootholds;
    private final List<ClimbableSegment> climbables;
    private final List<FootholdCluster> clusters;
    private final Map<Integer, FootholdSegment> footholdsById;
    private final Map<Integer, ClimbableSegment> climbablesById;

    public MapGeometry(
            int requestedMapId,
            int sourceMapId,
            MapGeometryBounds bounds,
            List<FootholdSegment> footholds,
            List<ClimbableSegment> climbables,
            List<FootholdCluster> clusters) {
        this.requestedMapId = requestedMapId;
        this.sourceMapId = sourceMapId;
        this.bounds = Objects.requireNonNull(bounds);
        this.footholds = List.copyOf(footholds);
        this.walkableFootholds = this.footholds.stream()
                .filter(foothold -> !foothold.isWall())
                .toList();
        this.climbables = List.copyOf(climbables);
        this.clusters = List.copyOf(clusters);
        this.footholdsById = indexFootholds(this.footholds);
        this.climbablesById = indexClimbables(this.climbables);
    }

    public int requestedMapId() {
        return requestedMapId;
    }

    public int sourceMapId() {
        return sourceMapId;
    }

    public MapGeometryBounds bounds() {
        return bounds;
    }

    public List<FootholdSegment> footholds() {
        return footholds;
    }

    public List<FootholdSegment> walkableFootholds() {
        return walkableFootholds;
    }

    public List<ClimbableSegment> climbables() {
        return climbables;
    }

    public List<FootholdCluster> clusters() {
        return clusters;
    }

    public Optional<FootholdSegment> footholdById(int id) {
        return Optional.ofNullable(footholdsById.get(id));
    }

    public Optional<ClimbableSegment> climbableById(int id) {
        return Optional.ofNullable(climbablesById.get(id));
    }

    public boolean contains(double x, double y) {
        return bounds.contains(x, y);
    }

    public List<FootholdSegment> footholdsInXRange(double left, double right) {
        List<FootholdSegment> matches = new ArrayList<>();
        for (FootholdSegment foothold : footholds) {
            if (foothold.overlapsXRange(left, right)) {
                matches.add(foothold);
            }
        }
        return List.copyOf(matches);
    }

    public Optional<GeometryPoint> yAt(int footholdId, double x) {
        return footholdById(footholdId)
                .filter(foothold -> !foothold.isWall())
                .filter(foothold -> foothold.containsX(x))
                .map(foothold -> foothold.pointAtX(x));
    }

    public Optional<FootholdSegment> nearestFoothold(double x, double y) {
        GeometryPoint point = new GeometryPoint(x, y);
        return walkableFootholds.stream()
                .min(Comparator.comparingDouble(foothold -> foothold.nearestPoint(x, y).distanceSquared(point)));
    }

    public Optional<FootholdSegment> raycastDown(double x, double y) {
        return walkableFootholds.stream()
                .filter(foothold -> foothold.containsX(x))
                .filter(foothold -> foothold.yAt(x) >= y)
                .min(Comparator.comparingDouble(foothold -> foothold.yAt(x)));
    }

    private static Map<Integer, FootholdSegment> indexFootholds(List<FootholdSegment> footholds) {
        Map<Integer, FootholdSegment> index = new LinkedHashMap<>();
        for (FootholdSegment foothold : footholds) {
            if (index.put(foothold.id(), foothold) != null) {
                throw new IllegalArgumentException("duplicate foothold id " + foothold.id());
            }
        }
        return Collections.unmodifiableMap(index);
    }

    private static Map<Integer, ClimbableSegment> indexClimbables(List<ClimbableSegment> climbables) {
        Map<Integer, ClimbableSegment> index = new LinkedHashMap<>();
        for (ClimbableSegment climbable : climbables) {
            if (index.put(climbable.id(), climbable) != null) {
                throw new IllegalArgumentException("duplicate climbable id " + climbable.id());
            }
        }
        return Collections.unmodifiableMap(index);
    }
}
