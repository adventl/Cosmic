# AutoBattle 011 - Geometry and Clusters

## Scope

Implement the static map geometry layer required by AutoBattle pathfinding.

This phase parses WZ map geometry and creates a clean immutable geometry model. It does not build the final pathfinding graph yet, but it prepares enough indexed structure for the graph builder to create walk, climb, drop, and conservative jump edges in the next phase.

## Deliverables

- New package: `server.maps.geometry`.
- Immutable geometry model:
  - `MapGeometry`
  - `MapGeometryBounds`
  - `FootholdSegment`
  - `ClimbableSegment`
  - `GeometryPoint`
  - `FootholdCluster`
- Parser:
  - `MapGeometryParser`
- Geometry utility methods for y-at-x, range checks, nearest foothold, and downward raycast.
- Map identity metadata: requested map ID and geometry source map ID after `info/link` resolution.
- Unit or dev harness coverage for Henesys Hunting Ground I, map `104040000`.

## Non-Goals

- No `NavGraph` yet.
- No A* yet.
- No monster targeting yet.
- No server movement/autoplay.
- No client changes.
- No portal routing.

## Existing Code To Reuse Or Mirror

- `server.maps.MapFactory`
  - Existing WZ map path logic.
  - Existing handling of `info/link`.
  - Existing foothold parsing.
- `server.maps.FootholdTree`
  - Useful runtime ground lookup model.
  - Do not depend on it as the only geometry representation.
- `provider.DataProviderFactory`
- `provider.wz.WZFiles`

## Data To Parse

From `Map.wz/Map/MapX/<mapId>.img.xml`:

- `info`
  - `link`
  - `VRTop`, `VRBottom`, `VRLeft`, `VRRight`
  - fallback `miniMap` bounds when needed
- `foothold`
  - WZ group/page/category names
  - foothold ID
  - `x1`, `y1`, `x2`, `y2`
  - `prev`, `next`
- `ladderRope`
  - climbable ID
  - `x`, `y1`, `y2`
  - `l`
  - `uf`
  - `page`

## Geometry Model

### `FootholdSegment`

Fields:

- `int id`
- `int group`
- `int category`
- `int x1`
- `int y1`
- `int x2`
- `int y2`
- `int prev`
- `int next`

Methods:

- `boolean isWall()`
- `boolean isHorizontal()`
- `boolean containsX(double x)`
- `double yAt(double x)`
- `double minX()`
- `double maxX()`
- `double minY()`
- `double maxY()`
- `double length()`
- `GeometryPoint pointAtX(double x)`

Important:

- `yAt` must use double math, not integer division.
- Wall footholds should not be treated as walkable floor.

### `ClimbableSegment`

Fields:

- `int id`
- `int x`
- `int y1`
- `int y2`
- `int l`
- `int uf`
- `int page`

Methods:

- `int topY()`
- `int bottomY()`
- `double height()`
- `boolean containsY(double y)`

Interpretation:

- Treat all entries as vertical climbable segments for V1.
- Preserve `l`, `uf`, and `page` for later refinement.

### `FootholdCluster`

Purpose:

- Group footholds into static connected floor regions before graph generation.
- A cluster is based on `prev`/`next` connectivity over non-wall footholds.
- This is not the final path graph. It is a coarse connectivity helper for diagnostics, target projection, and graph builder sanity checks.

Fields:

- `int id`
- `Set<Integer> footholdIds`
- `MapGeometryBounds bounds`

Build rule:

- Create an undirected relationship between footholds when `prev` or `next` points to another non-wall foothold.
- Compute connected components.
- Ignore `prev` or `next` value `0`.

### Map Identity And Linked Maps

`MapGeometry` should preserve both IDs:

- `requestedMapId`: the map ID requested by the caller.
- `sourceMapId`: the map ID whose WZ geometry was actually parsed after following `info/link`.

This matters because `MapFactory` uses linked map data for shared geometry while still constructing the runtime `MapleMap` for the requested map ID.

## Parser Plan

1. Add `MapGeometryParser`.
2. Add a method:

```java
public MapGeometry parse(int mapId)
```

3. Resolve WZ map path using the same padded map name convention as `MapFactory`.
4. Read map data through `DataProviderFactory.getDataProvider(WZFiles.MAP)`.
5. Read the requested map's `info`.
6. If requested `info/link` is present, resolve the linked map and parse geometry from the linked map data.
7. Preserve both requested and geometry source map IDs.
8. Parse bounds in a way that matches runtime map bounds: prefer requested map `info`, then fall back to source map/minimap data when needed.
9. Parse all footholds from the source map data.
10. Parse `ladderRope` from the source map data if present.
11. Build foothold ID lookup.
12. Build foothold clusters.
13. Return immutable `MapGeometry`.

## Edge Cases

- Map has `info/link`.
- Linked map preserves requested map ID and parsed geometry source map ID.
- Map has no `ladderRope`.
- Foothold references `prev`/`next` ID that is not present.
- Foothold has reversed x order.
- Foothold is vertical wall.
- Map uses minimap bounds fallback.
- `ladderRope` top and bottom are reversed.

## Validation On `104040000`

Add a test or dev harness that asserts:

- Geometry parser returns non-null geometry.
- Foothold count is greater than zero.
- Non-wall foothold count is greater than zero.
- Map bounds are non-empty.
- Cluster count is greater than zero.
- Climbable count is logged or asserted if present.
- Every parsed foothold has an ID.
- `yAt` works for at least one non-horizontal sloped foothold if present.

## Test Instructions

Add JUnit tests under:

```text
Cosmic/src/test/java/server/maps/geometry
```

Recommended test classes:

- `FootholdSegmentTest`
- `ClimbableSegmentTest`
- `FootholdClusterTest`
- `MapGeometryParserTest`

Required test coverage:

- Pure unit test: `FootholdSegment.yAt` uses double interpolation and handles reversed x order.
- Pure unit test: vertical footholds are treated as walls and excluded from walkable cluster construction.
- Pure unit test: `ClimbableSegment.topY`, `bottomY`, and `containsY` work when WZ `y1` and `y2` arrive in either order.
- Pure unit test: `FootholdCluster` builds deterministic connected components from `prev`/`next`, ignores missing links, and ignores link value `0`.
- WZ-backed parser test: `MapGeometryParser.parse(104040000)` returns non-empty bounds, footholds, non-wall footholds, and clusters.
- WZ-backed parser test: parsed footholds preserve `id`, `prev`, and `next`.
- WZ-backed parser test: parsed climbables preserve raw `x`, `y1`, `y2`, `l`, `uf`, and `page` when the map has climbables.

Run from `Cosmic`:

```text
mvn test -Dtest=FootholdSegmentTest,ClimbableSegmentTest,FootholdClusterTest,MapGeometryParserTest
```

## Acceptance Criteria

- `MapGeometryParser.parse(104040000)` succeeds.
- `MapGeometry` exposes deterministic requested and geometry source map IDs.
- Parsed footholds preserve `prev` and `next`.
- Parsed climbables preserve `x`, `y1`, `y2`, `l`, `uf`, and `page`.
- `MapGeometry` is immutable after construction.
- Foothold clusters are deterministic.
- Unit tests cover segment math, climbable normalization, and cluster construction.
- A WZ-backed parser test covers map `104040000`.
- Tests do not require a live server, logged-in client, or database state.
- Existing `MapFactory` behavior is unchanged.

## Implementation Order

1. Add `GeometryPoint`.
2. Add `MapGeometryBounds`.
3. Add `FootholdSegment`.
4. Add `ClimbableSegment`.
5. Add `FootholdCluster`.
6. Add `MapGeometry`.
7. Add `MapGeometryParser`.
8. Add parser test/dev harness for `104040000`.
9. Run Maven tests or at least compile.
