package server.maps.geometry;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ClimbableSegmentTest {

    @Test
    void normalizesTopAndBottomWhenYValuesAreReversed() {
        ClimbableSegment climbable = new ClimbableSegment(1, 100, 250, -50, 1, 1, 2);

        assertEquals(-50, climbable.topY());
        assertEquals(250, climbable.bottomY());
        assertEquals(300.0, climbable.height());
        assertTrue(climbable.containsY(-50));
        assertTrue(climbable.containsY(100));
        assertTrue(climbable.containsY(250));
        assertFalse(climbable.containsY(-51));
        assertFalse(climbable.containsY(251));
    }
}
