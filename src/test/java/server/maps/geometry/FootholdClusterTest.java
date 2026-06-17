package server.maps.geometry;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

class FootholdClusterTest {

    @Test
    void buildsDeterministicConnectedComponentsAndIgnoresWallsAndMissingLinks() {
        List<FootholdSegment> footholds = List.of(
                new FootholdSegment(3, 0, 0, 20, 0, 30, 0, 2, 0),
                new FootholdSegment(1, 0, 0, 0, 0, 10, 0, 0, 2),
                new FootholdSegment(2, 0, 0, 10, 0, 20, 0, 1, 3),
                new FootholdSegment(4, 0, 0, 40, 0, 40, 40, 3, 5),
                new FootholdSegment(5, 0, 0, 50, 0, 60, 0, 4, 0),
                new FootholdSegment(6, 0, 0, 70, 0, 80, 0, 999, 0));

        List<FootholdCluster> clusters = FootholdCluster.buildClusters(footholds);

        assertEquals(3, clusters.size());
        assertEquals(1, clusters.get(0).id());
        assertEquals(Set.of(1, 2, 3), clusters.get(0).footholdIds());
        assertEquals(new MapGeometryBounds(0, 0, 30, 0), clusters.get(0).bounds());
        assertEquals(Set.of(5), clusters.get(1).footholdIds());
        assertEquals(Set.of(6), clusters.get(2).footholdIds());
        assertFalse(clusters.stream().anyMatch(cluster -> cluster.footholdIds().contains(4)));
    }
}
