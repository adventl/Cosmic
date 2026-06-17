package server.maps.geometry;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class MapGeometryParserTest {
    private static final int HENESYS_HUNTING_GROUND_1 = 104040000;
    private static final int LINKED_TEST_MAP = 100020101;
    private static final int LINKED_TEST_SOURCE_MAP = 100020100;

    private static MapGeometryParser parser;
    private static MapGeometry geometry;

    @BeforeAll
    static void setUp() {
        parser = new MapGeometryParser();
        geometry = parser.parse(HENESYS_HUNTING_GROUND_1);
    }

    @Test
    void parsesHenesysHuntingGroundGeometry() {
        assertNotNull(geometry);
        assertEquals(HENESYS_HUNTING_GROUND_1, geometry.requestedMapId());
        assertEquals(HENESYS_HUNTING_GROUND_1, geometry.sourceMapId());
        assertFalse(geometry.bounds().isEmpty());
        assertFalse(geometry.footholds().isEmpty());
        assertFalse(geometry.walkableFootholds().isEmpty());
        assertFalse(geometry.clusters().isEmpty());
        assertFalse(geometry.climbables().isEmpty());
        assertTrue(geometry.footholds().stream().allMatch(foothold -> foothold.id() > 0));
    }

    @Test
    void parsedFootholdsPreserveIdsAndLinks() {
        FootholdSegment foothold = geometry.footholdById(1).orElseThrow();

        assertEquals(1, foothold.id());
        assertEquals(14, foothold.prev());
        assertEquals(2, foothold.next());
    }

    @Test
    void parsedClimbablesPreserveRawValues() {
        ClimbableSegment climbable = geometry.climbableById(1).orElseThrow();

        assertEquals(1, climbable.id());
        assertEquals(-70, climbable.x());
        assertEquals(-83, climbable.y1());
        assertEquals(105, climbable.y2());
        assertEquals(1, climbable.l());
        assertEquals(1, climbable.uf());
        assertEquals(2, climbable.page());
    }

    @Test
    void preservesRequestedAndLinkedSourceMapIds() {
        MapGeometry linkedGeometry = parser.parse(LINKED_TEST_MAP);

        assertEquals(LINKED_TEST_MAP, linkedGeometry.requestedMapId());
        assertEquals(LINKED_TEST_SOURCE_MAP, linkedGeometry.sourceMapId());
        assertFalse(linkedGeometry.footholds().isEmpty());
    }

    @Test
    void exposesGeometryLookupUtilities() {
        Optional<FootholdSegment> slopedFoothold = geometry.walkableFootholds().stream()
                .filter(foothold -> !foothold.isHorizontal())
                .findFirst();

        assertTrue(slopedFoothold.isPresent());
        FootholdSegment foothold = slopedFoothold.orElseThrow();
        double midX = (foothold.minX() + foothold.maxX()) / 2.0;
        GeometryPoint point = geometry.yAt(foothold.id(), midX).orElseThrow();

        assertEquals(midX, point.x(), 0.000001);
        assertEquals(foothold.yAt(midX), point.y(), 0.000001);
        assertFalse(geometry.footholdsInXRange(midX, midX).isEmpty());
        assertTrue(geometry.nearestFoothold(midX, point.y() - 100).isPresent());
        assertTrue(geometry.raycastDown(midX, point.y() - 100).isPresent());
    }

    @Test
    void geometryCollectionsAreImmutable() {
        assertThrows(UnsupportedOperationException.class, () -> geometry.footholds().clear());
        assertThrows(UnsupportedOperationException.class, () -> geometry.climbables().clear());
        assertThrows(UnsupportedOperationException.class, () -> geometry.clusters().clear());
        assertThrows(UnsupportedOperationException.class, () -> geometry.clusters().get(0).footholdIds().clear());
    }
}
