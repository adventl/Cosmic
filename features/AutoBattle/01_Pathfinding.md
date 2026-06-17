# AutoBattle 01 - Pathfinding

## Purpose

This plan defines the first AutoBattle milestone: server-side same-map path planning. It does not implement offline character execution, combat loops, loot handling, or client UI changes. The path planner is intended to become the route provider for a later server-side AutoBattle controller.

## Locked Requirements

- V1 is server-side path planning only.
- V1 must not require client modifications.
- V1 pathfinding is same-map only.
- V1 does not use portals or change maps.
- V1 supports walking, ladder/rope climbing, simple drop movement, and conservative normal jumps.
- V1 uses a single default movement profile: basic walker-climber-jumper.
- V1 targets monsters using simple monster positions and simple attack-position candidates.
- Class, job, skill, hitbox, and skill-range-aware targeting are later work.
- Dynamic hazard avoidance is later work.
- The first validation map is Henesys Hunting Ground I, map ID `104040000`.
- Static nav artifacts use the `WZNavV1` cache layout.

## Chosen Static Cache Layout

Use a generated WZ-adjacent cache:

```text
Cosmic/wz/WZNavV1/<mapId>.nav
Cosmic/wz/WZNavV1/<mapId>.debug.txt
```

The `.nav` file is the runtime artifact. The optional `.debug.txt` file is for development and visual/debug inspection.

Rationale:

- The feature depends on WZ geometry.
- The server already supports custom WZ roots through `wz-path`.
- Keeping generated nav data under the WZ root makes it easy to pair a WZ set with its matching nav cache.

## Target Runtime Flow

```text
Character starts auto command
  -> server finds candidate monsters on current map
  -> NavigationManager gets or builds WZNavV1 graph for map
  -> target resolver creates simple attack-position candidates
  -> pathfinder finds cheapest reachable path
  -> later AutoBattle controller consumes path steps
```

V1 stops at producing a `PathResult`. It does not move the character.

## Proposed Packages

```text
server.maps.geometry
  MapGeometry
  MapGeometryParser
  MapGeometryBounds
  FootholdSegment
  ClimbableSegment

server.maps.nav
  AStarPathFinder
  AttackProfile
  MapNavGraphBuilder
  MonsterPathQueryService
  MonsterPathResult
  MovementProfile
  NavEdge
  NavEdgeType
  NavGraph
  NavNode
  NavNodeKind
  NavigationManager
  PathQuery
  PathResult
  PathStep
  TargetResolver
  WZNavV1Codec
```

## Component Implementation Options

### 1. Geometry Parsing

Option A - Standalone parser beside `MapFactory`

- Create `MapGeometryParser` that reads the same WZ map data as `MapFactory`.
- It follows `info/link`.
- It parses footholds, ladder/rope, bounds, and static portals if useful later.
- `MapFactory` remains focused on building `MapleMap`.

Pros:

- Clean ownership.
- Easy to test without loading a full `MapleMap`.
- Avoids changing existing runtime map behavior.

Cons:

- Some map path/link logic is duplicated unless extracted carefully.

Option B - Extract shared parsing from `MapFactory`

- Move map-name and linked-map resolution into shared helper APIs.
- Both `MapFactory` and `MapGeometryParser` use those helpers.

Pros:

- Reduces duplicated WZ lookup logic.
- Safer long term.

Cons:

- Touches more existing map-loading code.

Option C - Add geometry fields directly to `MapleMap`

- Extend `MapleMap` to store full geometry and nav data.

Pros:

- Fast to wire.

Cons:

- Pollutes `MapleMap`.
- Makes pathfinding harder to test independently.
- Couples static nav data to per-channel runtime maps.

Recommendation:

- Use Option A first, with a small shared helper if needed.
- Avoid storing nav graph on `MapleMap`.

### 2. Geometry Model

Option A - Immutable records/classes

- `FootholdSegment` stores `id`, `x1`, `y1`, `x2`, `y2`, `prev`, `next`, and WZ grouping metadata.
- `ClimbableSegment` stores `id`, `x`, `y1`, `y2`, `l`, `uf`, `page`.
- `MapGeometry` stores immutable lists and lookup maps.

Pros:

- Thread-safe and cache-friendly.
- Good fit for shared nav data.

Cons:

- Builders are needed during parsing.

Option B - Mutable objects throughout

Pros:

- Simple to construct.

Cons:

- More defensive copying needed.
- Easier to accidentally mutate shared nav data.

Option C - Reuse existing `Foothold`

Pros:

- Less code.

Cons:

- Existing `Foothold` is too narrow for nav building.
- Current y interpolation uses integer math.

Recommendation:

- Use immutable geometry records/classes plus builder lists during parsing.

### 3. Climbable Geometry Interpretation

Option A - Preserve raw data and use minimal interpretation

- Treat each `ladderRope` as a vertical climb segment.
- Store `l`, `uf`, and `page` but do not overfit behavior to unknown flags yet.

Pros:

- Low risk.
- Keeps raw data available for later refinement.

Cons:

- Some ladder/rope edge cases may need later correction.

Option B - Fully interpret all flags now

Pros:

- Potentially more accurate.

Cons:

- Requires confidence in old WZ semantics.
- Higher risk of blocking V1.

Option C - Ignore flags and treat all climbables identically

Pros:

- Fastest.

Cons:

- Loses useful metadata.

Recommendation:

- Use Option A.

### 4. Spatial Lookup

Option A - Linear scans

Pros:

- Simple and fine for first map tests.

Cons:

- May get slow during all-map precompute or repeated queries.

Option B - Uniform x-buckets

- Bucket footholds and climbables by x-range.
- Use for nearest foothold, raycast down, climb attach lookup, and jump candidate lookup.

Pros:

- Simple and fast enough.
- Easier than a quadtree.

Cons:

- Needs tuning bucket size.

Option C - Quadtree or interval tree

Pros:

- More general.

Cons:

- More implementation complexity.

Recommendation:

- Start with Option A inside the parser and graph builder.
- Move to Option B once correctness is verified or if profiling shows cost.

### 5. Graph Nodes

Option A - Endpoints and climb attachments only

Pros:

- Small graph.

Cons:

- Poor path coverage for jumps/drops and monster attack positions.

Option B - Endpoints, climb attachments, and sampled foothold points

- Add samples every fixed distance on long footholds.
- Add nodes near monster target projections dynamically.

Pros:

- Good enough coverage.
- Predictable graph size.

Cons:

- Requires sampling constants.

Option C - Dense navigation mesh

Pros:

- Rich path coverage.

Cons:

- Too much for V1.

Recommendation:

- Use Option B.

### 6. Walk Edges

Option A - Only use WZ `prev` and `next`

Pros:

- Simple.

Cons:

- Does not model moving along an entire foothold unless endpoints are connected.

Option B - Connect all nodes on the same foothold plus `prev`/`next`

Pros:

- Accurate enough.
- Supports dynamic target attachment on the same platform.

Cons:

- More edges.

Option C - Continuous path segments without graph samples

Pros:

- More elegant.

Cons:

- Harder to integrate with A* and jump/drop edges.

Recommendation:

- Use Option B.

### 7. Climb Edges

Option A - Attach top/bottom to nearest footholds within tolerance

- For each climbable top and bottom point, find nearby non-wall footholds.
- Add bidirectional `CLIMB` edge along the segment.
- Add short `WALK` connector edges from platform node to climb node.

Pros:

- Simple and robust.

Cons:

- Tolerance needs testing.

Option B - Require page/group match

Pros:

- May avoid false attachments.

Cons:

- Could miss valid connections if page metadata is not sufficient.

Option C - Attach to every foothold intersecting climb x-range

Pros:

- More complete.

Cons:

- More false positives.

Recommendation:

- Use Option A.
- Use page/group metadata only as a tie breaker or debug signal.

### 8. Drop Edges

Option A - Generate drops from sampled foothold nodes

- For each candidate node, raycast downward to the next lower foothold.
- Add one-way `DROP` edge if landing is reasonable.

Pros:

- Predictable and safe.

Cons:

- May miss some useful drops.

Option B - Generate drops from every graph node

Pros:

- More complete.

Cons:

- More graph noise.

Option C - Compute drop edges dynamically during pathfinding

Pros:

- Smaller static graph.

Cons:

- More pathfinder complexity.

Recommendation:

- Use Option A.

### 9. Jump Edges

Option A - Conservative threshold-based jumps

- Candidate to candidate only.
- Use strict max horizontal distance, max upward delta, max downward delta.
- Reject if a wall foothold blocks the horizontal span.

Pros:

- Easy to implement.
- Low false-positive risk if constants are conservative.

Cons:

- Misses valid jumps.

Option B - Conservative sampled jump simulation

- Simulate a small set of normal-jump arcs with default speed/jump.
- Reject if sampled arc intersects wall segments or lands outside a foothold.

Pros:

- More realistic than thresholds.
- Still conservative.

Cons:

- More code and test cases.

Option C - Pixel-perfect Maple physics

Pros:

- Best eventual accuracy.

Cons:

- Not needed for V1.
- Requires much deeper movement-model work.

Recommendation:

- Use Option A for the first implementation prompt.
- Upgrade to Option B after basic pathfinding works on `104040000`.

### 10. Target Resolution

Option A - Path to monster projected foothold point

Pros:

- Simple.

Cons:

- Bad for attacks because standing inside a monster is not always useful.

Option B - Generate simple left/right attack candidate points

- Project monster to a foothold.
- Generate points left and right by default attack distance.
- Add same-foothold preference.
- Choose cheapest reachable path.

Pros:

- Good V1 behavior.
- No class/skill dependency.

Cons:

- Not job optimal.

Option C - Skill-aware target positions

Pros:

- Better for real AutoBattle.

Cons:

- Later feature.

Recommendation:

- Use Option B.

### 11. Pathfinder

Option A - A*

Pros:

- Fast and standard.
- Good when the graph grows.

Cons:

- Needs a consistent heuristic.

Option B - Dijkstra

Pros:

- Simpler and always correct without heuristic concerns.

Cons:

- Slower on larger maps.

Option C - BFS

Pros:

- Very simple.

Cons:

- Bad because movement costs differ.

Recommendation:

- Use A* with a conservative heuristic.
- Keep the heuristic admissible: divide straight-line distance by the fastest movement speed represented in `MovementProfile`, or use zero-cost heuristic/Dijkstra mode when the cost model is uncertain.
- Keep Dijkstra as a fallback mode for tests if useful.

### 12. WZNavV1 Serialization

Option A - Binary codec using `DataInputStream` and `DataOutputStream`

Pros:

- No new dependencies.
- Compact and fast.

Cons:

- Harder to inspect by hand.

Option B - YAML using existing dependency

Pros:

- Human-readable.
- Existing dependency available.

Cons:

- Larger and slower.
- More fragile for large graphs.

Option C - Java serialization

Pros:

- Fast to code.

Cons:

- Brittle, unsafe, and version-hostile.

Recommendation:

- Use Option A for `.nav`.
- Add optional `.debug.txt` for human inspection.

### 13. Lazy Loading and Cache Policy

Option A - Build on missing file, then cache in memory

- `NavigationManager.getGraph(mapId)` checks memory.
- If absent, load `WZNavV1/<mapId>.nav`.
- If file missing, build from WZ and write it.

Pros:

- Easy development flow.
- No separate prebuild step required.

Cons:

- First query on an uncached map can be slow.

Option B - Require prebuilt cache

Pros:

- Predictable runtime.

Cons:

- Slower iteration.

Option C - Background prebuild for popular maps

Pros:

- Better runtime UX later.

Cons:

- Not needed for V1.

Recommendation:

- Use Option A.
- Add config switches later for strict production behavior.

### 14. Debug and Validation

Option A - GM commands

- `!navnearest`
- `!navmonster <objectId>`
- Print target, path cost, and typed path steps.

Pros:

- Fast in-game validation.

Cons:

- Requires command wiring.

Option B - Unit/integration tests only

Pros:

- Keeps game commands untouched.

Cons:

- Harder to visually validate.

Option C - Graph dump

- Write `.debug.txt` or simple DOT-like output.

Pros:

- Great for diagnosing graph construction.

Cons:

- Not interactive.

Recommendation:

- Use Option B and C first.
- Add Option A once path results are stable.

## Milestone Implementation Scope

The extra phase files split this milestone into implementation-sized prompts:

1. `011_Geometry_And_Clusters.md` - WZ geometry and immutable geometry helpers.
2. `012_Graph_And_AStar.md` - static graph building plus point-to-point path search.
3. `013_WZNavV1_Cache.md` - binary cache codec, lazy loading, and in-memory graph cache.
4. `014_Monster_Target_Path_Queries.md` - runtime-facing monster target path queries.

For actual coding work, prefer implementing one phase file at a time. The complete milestone still includes:

1. `MapGeometryParser` for footholds and ladder/rope.
2. Immutable geometry model.
3. `MapNavGraphBuilder` with walk, climb, drop, and conservative jump edges.
4. `AStarPathFinder`.
5. `NavigationManager` with in-memory lazy cache.
6. `WZNavV1Codec` build-on-miss cache under `wz/WZNavV1`.
7. Basic target resolver for nearest reachable monster.
8. Tests or a dev harness for `104040000`.

Do not include:

- Offline AutoBattle movement execution.
- Packet broadcasting for server-authored movement.
- Combat decisions.
- Looting decisions.
- Portal routing.
- Client changes.
- Class/skill-specific targeting.

## Test Instructions

Use the existing Maven/JUnit setup in `Cosmic`.

- Add tests under `Cosmic/src/test/java`, matching the production package where possible.
- Use JUnit Jupiter; the project already has JUnit 5 configured in `Cosmic/pom.xml`.
- Prefer pure unit tests for math, graph building, A*, target selection, and serialization.
- Add narrow WZ-backed integration tests using Henesys Hunting Ground I, map `104040000`, for end-to-end parser/graph/cache smoke coverage.
- Do not require a live server, a logged-in client, or database state for V1 pathfinding tests.
- Cache tests should use a temporary cache root or injectable path resolver so tests do not leave nondeterministic files under `Cosmic/wz/WZNavV1`.
- Keep assertions invariant-based when reading real WZ data: assert non-empty geometry, valid edge/node relationships, and successful known paths instead of hardcoding fragile total counts.
- Run targeted tests during development, then run the full module test suite from `Cosmic`:

```text
mvn test
```

## Acceptance Criteria

- The server can parse geometry for Henesys Hunting Ground I, `104040000`.
- The parser finds footholds and climbables when present.
- The graph builder creates walk, climb, drop, and conservative jump edges.
- Missing `wz/WZNavV1/104040000.nav` is built server-side and then reused during normal runtime/manual validation.
- Automated cache tests use a temporary cache root or injected path resolver rather than mutating the real WZ cache directory.
- A path query from a character position to a reachable monster returns a `PathResult`.
- The result contains ordered typed steps.
- Unreachable monsters are reported as unreachable, not routed through impossible terrain.
- Dedicated tests exist for geometry/clusters, graph/A*, cache round-trip/loading, and monster target path queries.
- Tests run without client changes, a live game client, or a live server session.
- No client file or packet changes are required.

## Known Later Work

- Pixel-accurate jump physics.
- Character-specific movement profiles.
- Skill-aware attack positioning.
- Mob hitbox parsing.
- Dynamic hazard avoidance.
- Stuck detection.
- Offline/server-authored character movement.
- Combat loop.
- Loot loop.
- Admin/config limits for AutoBattle.
