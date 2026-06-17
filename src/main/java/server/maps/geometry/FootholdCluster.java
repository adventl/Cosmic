package server.maps.geometry;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;

public record FootholdCluster(int id, Set<Integer> footholdIds, MapGeometryBounds bounds) {
    public FootholdCluster {
        Objects.requireNonNull(footholdIds);
        Objects.requireNonNull(bounds);
        footholdIds = Collections.unmodifiableSet(new TreeSet<>(footholdIds));
    }

    public static List<FootholdCluster> buildClusters(Collection<FootholdSegment> footholds) {
        Objects.requireNonNull(footholds);

        Map<Integer, FootholdSegment> walkableById = new TreeMap<>();
        for (FootholdSegment foothold : footholds) {
            if (foothold.isWall()) {
                continue;
            }
            if (walkableById.put(foothold.id(), foothold) != null) {
                throw new IllegalArgumentException("duplicate foothold id " + foothold.id());
            }
        }

        Map<Integer, Set<Integer>> adjacency = new TreeMap<>();
        for (Integer footholdId : walkableById.keySet()) {
            adjacency.put(footholdId, new TreeSet<>());
        }

        for (FootholdSegment foothold : walkableById.values()) {
            link(adjacency, walkableById, foothold.id(), foothold.prev());
            link(adjacency, walkableById, foothold.id(), foothold.next());
        }

        List<FootholdCluster> clusters = new ArrayList<>();
        Set<Integer> visited = new HashSet<>();
        for (Integer startId : adjacency.keySet()) {
            if (visited.contains(startId)) {
                continue;
            }

            TreeSet<Integer> componentIds = new TreeSet<>();
            ArrayDeque<Integer> queue = new ArrayDeque<>();
            queue.add(startId);
            visited.add(startId);

            while (!queue.isEmpty()) {
                int current = queue.removeFirst();
                componentIds.add(current);

                for (Integer next : adjacency.get(current)) {
                    if (visited.add(next)) {
                        queue.addLast(next);
                    }
                }
            }

            List<FootholdSegment> componentFootholds = componentIds.stream()
                    .map(walkableById::get)
                    .toList();
            clusters.add(new FootholdCluster(
                    clusters.size() + 1,
                    componentIds,
                    MapGeometryBounds.fromFootholds(componentFootholds)));
        }

        return List.copyOf(clusters);
    }

    private static void link(
            Map<Integer, Set<Integer>> adjacency,
            Map<Integer, FootholdSegment> walkableById,
            int from,
            int to) {
        if (to == 0 || !walkableById.containsKey(to)) {
            return;
        }

        adjacency.get(from).add(to);
        adjacency.get(to).add(from);
    }
}
