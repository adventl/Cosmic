package server.maps.nav;

public record MovementProfile(
        double walkPixelsPerSecond,
        double climbPixelsPerSecond,
        double jumpMaxHorizontal,
        double jumpMaxUp,
        double jumpMaxDown,
        double dropPenalty,
        double jumpPenalty,
        double attachToleranceX,
        double attachToleranceY,
        double footholdSampleInterval) {

    public MovementProfile {
        requirePositive(walkPixelsPerSecond, "walkPixelsPerSecond");
        requirePositive(climbPixelsPerSecond, "climbPixelsPerSecond");
        requirePositive(jumpMaxHorizontal, "jumpMaxHorizontal");
        requirePositive(jumpMaxUp, "jumpMaxUp");
        requirePositive(jumpMaxDown, "jumpMaxDown");
        requireNonNegative(dropPenalty, "dropPenalty");
        requireNonNegative(jumpPenalty, "jumpPenalty");
        requirePositive(attachToleranceX, "attachToleranceX");
        requirePositive(attachToleranceY, "attachToleranceY");
        requirePositive(footholdSampleInterval, "footholdSampleInterval");
    }

    public static MovementProfile basicWalkerClimberJumper() {
        return new MovementProfile(
                125.0,
                70.0,
                120.0,
                80.0,
                150.0,
                0.6,
                0.35,
                12.0,
                18.0,
                80.0);
    }

    public double fastestPixelsPerSecond() {
        return Math.max(walkPixelsPerSecond, climbPixelsPerSecond);
    }

    private static void requirePositive(double value, String name) {
        if (!Double.isFinite(value) || value <= 0.0) {
            throw new IllegalArgumentException(name + " must be positive and finite");
        }
    }

    private static void requireNonNegative(double value, String name) {
        if (!Double.isFinite(value) || value < 0.0) {
            throw new IllegalArgumentException(name + " must be non-negative and finite");
        }
    }
}
