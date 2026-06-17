# AutoBattle 012 - Graph and A*

## Scope

Build the same-map navigation graph from `MapGeometry` and implement path search over that graph.

This phase consumes the output of `011_Geometry_And_Clusters`. It does not load or save static cache files yet, and it does not select monster targets yet.

## Deliverables

- New package: `server.maps.nav`.
- Graph model:
  - `NavGraph`
  - `NavNode`
  - `NavEdge`
  - `NavEdgeType`
- Movement model:
  - `MovementProfile`
- Graph builder:
  - `MapNavGraphBuilder`
- Path search:
  - `AStarPathFinder`
  - `PathQuery`
  - `PathResult`
  - `PathStep`
- Tests or dev harness using `104040000`.

## Non-Goals

- No `WZNavV1` serialization yet.
- No monster target selection yet.
- No AutoBattle movement execution.
- No portal routing.
- No class-specific movement.
- No pixel-perfect Maple physics.

## Graph Design

### `NavNode`

Fields:

- `int id`
- `double x`
- `double y`
- `Integer footholdId`
- `Integer climbableId`
- `NavNodeKind kind`

Suggested node kinds:

- `FOOTHOLD_ENDPOINT`
- `FOOTHOLD_SAMPLE`
- `CLIMB_TOP`
- `CLIMB_BOTTOM`
- `DROP_LANDING`
- `TEMP_START`
- `TEMP_TARGET`

Reserve `JUMP_SAMPLE` for a later sampled jump-simulation implementation. Do not generate that node kind in the threshold-only V1 graph unless the builder actually creates sampled jump arc nodes.

### `NavEdge`

Fields:

- `int fromNodeId`
- `int toNodeId`
- `NavEdgeType type`
- `double cost`
- optional `int sourceGeometryId`

Edge types:

- `WALK`
- `CLIMB`
- `DROP`
- `JUMP`
- `TEMP_CONNECTOR`

### `MovementProfile`

V1 profile: `basicWalkerClimberJumper`.

Fields:

- `double walkPixelsPerSecond`
- `double climbPixelsPerSecond`
- `double jumpMaxHorizontal`
- `double jumpMaxUp`
- `double jumpMaxDown`
- `double dropPenalty`
- `double jumpPenalty`
- `double attachToleranceX`
- `double attachToleranceY`
- `double footholdSampleInterval`

The constants should be conservative. False negatives are acceptable for V1. False positives are not.

## Graph Builder Plan

### Step 1 - Generate Foothold Nodes

For every non-wall foothold:

- Add endpoint node at `(x1, y1)`.
- Add endpoint node at `(x2, y2)`.
- Add sample nodes every `footholdSampleInterval` pixels along x.
- Track all nodes by foothold ID.

Do not create walk nodes on vertical wall footholds.

### Step 2 - Generate Walk Edges

For every non-wall foothold:

- Sort nodes on that foothold by x.
- Connect adjacent nodes bidirectionally with `WALK` edges.
- Cost = segment distance / walk speed.

For foothold `prev` and `next`:

- If target foothold exists and is non-wall, connect nearest endpoint/sample nodes with `WALK` edges when points are close enough.
- If they are not close, log/debug but do not force a fantasy edge.

### Step 3 - Generate Climb Nodes And Edges

For every `ClimbableSegment`:

- Create `CLIMB_TOP` at `(x, topY)`.
- Create `CLIMB_BOTTOM` at `(x, bottomY)`.
- Add bidirectional `CLIMB` edge between them.
- Cost = height / climb speed.

Attach climb nodes to nearby foothold nodes:

- Find nearest non-wall foothold point near `(x, topY)`.
- Find nearest non-wall foothold point near `(x, bottomY)`.
- Require x/y tolerance.
- Add short static `WALK` connector edges.

Reserve `TEMP_CONNECTOR` for dynamic start/target query overlays, not persisted climb attachments.

If an attachment is missing:

- Keep the climb edge.
- Write debug warning.
- Do not connect it to impossible platforms.

### Step 4 - Generate Drop Edges

For each foothold sample node:

- Raycast downward from just below the node.
- Find first lower non-wall foothold.
- Reject same foothold.
- Reject landings too far below if needed.
- Create landing node if one does not already exist near the landing point.
- Add one-way `DROP` edge.
- Cost = drop penalty + vertical distance factor.

### Step 5 - Generate Conservative Jump Edges

Candidate nodes:

- Foothold endpoints.
- Foothold samples.
- Attached `CLIMB_TOP` and `CLIMB_BOTTOM` nodes.

For each candidate pair:

- Destination must be on a different foothold or meaningfully separated on the same foothold.
- Horizontal delta <= `jumpMaxHorizontal`.
- Upward delta <= `jumpMaxUp`.
- Downward delta <= `jumpMaxDown`.
- Reject if a vertical wall foothold blocks the horizontal span.
- Add one-way or bidirectional `JUMP` edge depending on deltas.

Cost:

- `jumpPenalty + distance / walkPixelsPerSecond`.

Keep conservative thresholds small for V1.

## A* Plan

Inputs:

- `NavGraph`
- start node ID
- target node IDs or one target node ID
- `MovementProfile`

Algorithm:

1. Use priority queue ordered by `g + h`.
2. `g` is accumulated edge cost.
3. `h` is Euclidean distance to closest target divided by the fastest movement speed represented by `MovementProfile`.
4. Stop when a target node is reached.
5. Reconstruct node and edge path.
6. Convert to `PathResult`.

If the movement cost model makes an admissible heuristic unclear, use `h = 0` for that query and treat it as Dijkstra. Correctness matters more than speed for V1.

Path result:

- `boolean reachable`
- `double totalCost`
- `List<PathStep> steps`
- optional failure reason

Path steps:

- Coalesce adjacent same-type edges where sensible.
- Preserve typed movement instructions.

## Dynamic Start And Target Projection

This phase should support a low-level point query for tests:

```java
PathResult findPath(NavGraph graph, Point start, Point target, MovementProfile profile)
```

Projection strategy:

- Project start to nearest walkable foothold.
- Project target to nearest walkable foothold.
- Create temporary start/target nodes.
- Connect them to nearby static nodes on the same foothold.
- Run A*.

Do not mutate the cached static `NavGraph` while adding temporary nodes. Use an immutable query overlay, a copied adjacency view, or another per-query structure that leaves the shared graph unchanged.

This does not expose user clicking. It exists for tests and later monster target resolution.

## Validation On `104040000`

Add tests/dev harness that verifies:

- Graph node count > 0.
- Walk edge count > 0.
- Drop edge count is produced when appropriate.
- Jump edge generation runs and reports edge count.
- A path between two known same-platform points succeeds.
- A path across a climbable succeeds if the map has climbables.
- An unreachable synthetic target fails cleanly.

## Test Instructions

Add JUnit tests under:

```text
Cosmic/src/test/java/server/maps/nav
```

Recommended test classes:

- `MapNavGraphBuilderTest`
- `AStarPathFinderTest`
- `PathProjectionTest`

Required test coverage:

- Pure unit test: a single foothold produces ordered nodes and bidirectional `WALK` edges.
- Pure unit test: adjacent foothold nodes are connected deterministically and edge costs are positive.
- Pure unit test: a climbable attaches to nearby top and bottom footholds only when within tolerance.
- Pure unit test: `DROP` edges are one-way and land on the first valid lower foothold.
- Pure unit test: conservative `JUMP` generation accepts a small reachable gap and rejects an extreme gap.
- Pure unit test: A* returns the cheapest path on a hand-built graph with competing routes.
- Pure unit test: A* returns a structured unreachable result when no target can be reached.
- WZ-backed smoke test: build a graph for `104040000` and assert non-zero nodes, non-zero walk edges, typed path output for a known same-platform point query, and clean failure for an impossible synthetic target.

Prefer hand-built `MapGeometry` fixtures for exact assertions. Use `104040000` only for smoke and integration checks, with invariant-based assertions instead of exact node or edge counts.

Run from `Cosmic`:

```text
mvn test -Dtest=MapNavGraphBuilderTest,AStarPathFinderTest,PathProjectionTest
```

## Acceptance Criteria

- `MapNavGraphBuilder` builds a deterministic graph for `104040000`.
- A* can return a path between projected points on the same map.
- Path results contain typed steps.
- Conservative jump edges do not bridge extreme impossible gaps.
- Unit tests cover walk, climb, drop, jump, projection, and A* failure behavior.
- A WZ-backed smoke test covers graph construction and point pathing on `104040000`.
- All generated edges reference valid node IDs and have positive costs.
- Graph and pathfinder tests run without a live server or client.
- The graph builder does not modify `MapleMap`.

## Implementation Order

1. Add `NavEdgeType`.
2. Add `NavNode`.
3. Add `NavEdge`.
4. Add `NavGraph`.
5. Add `MovementProfile`.
6. Add `PathStep`.
7. Add `PathResult`.
8. Add `PathQuery`.
9. Add `MapNavGraphBuilder`.
10. Add `AStarPathFinder`.
11. Add tests/dev harness for `104040000`.
