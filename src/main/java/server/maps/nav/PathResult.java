package server.maps.nav;

import java.util.List;

public record PathResult(
        boolean reachable,
        double totalCost,
        List<PathStep> steps,
        String failureReason) {

    public PathResult {
        steps = List.copyOf(steps);
    }

    public static PathResult reachable(double totalCost, List<PathStep> steps) {
        return new PathResult(true, totalCost, steps, null);
    }

    public static PathResult unreachable(String failureReason) {
        return new PathResult(false, Double.POSITIVE_INFINITY, List.of(), failureReason);
    }
}
