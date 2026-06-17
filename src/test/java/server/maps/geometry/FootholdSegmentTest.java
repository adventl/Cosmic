package server.maps.geometry;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class FootholdSegmentTest {

    @Test
    void yAtUsesDoubleInterpolation() {
        FootholdSegment foothold = new FootholdSegment(1, 0, 0, 0, 0, 3, 2, 0, 0);

        assertEquals(2.0 / 3.0, foothold.yAt(1), 0.000001);
        assertEquals(4.0 / 3.0, foothold.yAt(2), 0.000001);
    }

    @Test
    void yAtHandlesReversedXOrder() {
        FootholdSegment foothold = new FootholdSegment(1, 0, 0, 10, 10, 0, 0, 0, 0);

        assertTrue(foothold.containsX(5));
        assertEquals(5.0, foothold.yAt(5), 0.000001);
        assertEquals(new GeometryPoint(5, 5), foothold.pointAtX(5));
    }

    @Test
    void wallHasNoSingleYAtX() {
        FootholdSegment wall = new FootholdSegment(1, 0, 0, 10, 0, 10, 20, 0, 0);

        assertTrue(wall.isWall());
        assertThrows(IllegalStateException.class, () -> wall.yAt(10));
    }
}
