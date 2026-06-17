# AutoBattle 013 - WZNavV1 Cache

## Scope

Add server-side lazy loading and generated static cache files for pathfinding graphs.

This phase consumes geometry parsing and graph building from phases `011` and `012`. It stores generated nav graphs in the `WZNavV1` layout and reuses them on later requests.

## Deliverables

- `WZNavV1Codec`
- `NavigationManager`
- `WZNavV1` cache directory support:

```text
wz/WZNavV1/<mapId>.nav
wz/WZNavV1/<mapId>.debug.txt
```

- Build-on-miss behavior.
- In-memory immutable graph cache keyed by map ID.
- Basic source metadata in `.nav` files.

## Non-Goals

- No strict production stale-cache policy yet.
- No all-map prebuild job yet.
- No portal graph support.
- No AutoBattle movement execution.
- No client changes.

## Cache Location

Use the active WZ root:

```java
Path navRoot = WZFiles.MAP.getFile().getParent().resolve("WZNavV1");
```

With default WZ path this becomes:

```text
Cosmic/wz/WZNavV1
```

Rationale:

- The cache is tied to the active WZ data set.
- Custom `wz-path` users get a matching nav cache next to that WZ set.

## File Format

Use binary `.nav` files with `DataOutputStream` and `DataInputStream`.

Header:

- magic string: `WZNV`
- format version: `1`
- requested map ID
- geometry source map ID after `info/link` resolution
- movement profile version
- graph builder version
- source metadata string or hash placeholder
- node count
- edge count

Nodes:

- node ID
- x
- y
- kind ordinal/string ID
- foothold ID or `-1`
- climbable ID or `-1`

Edges:

- from node ID
- to node ID
- edge type ordinal/string ID
- cost
- source geometry ID or `-1`

Recommendation:

- Use explicit string names or stable integer IDs for enum values.
- Do not use Java object serialization.

## Debug File

Optional `.debug.txt` should include:

- requested map ID
- geometry source map ID
- node count by kind
- edge count by type
- unattached climbables
- rejected jump summary
- cluster count
- warnings

This file is not read by runtime.

## `NavigationManager`

Public API:

```java
public final class NavigationManager {
    public NavGraph getGraph(int mapId);
    public void clearCache();
    public void clearMap(int mapId);
}
```

Behavior:

1. Check `ConcurrentHashMap<Integer, NavGraph>`.
2. If graph exists, return it.
3. Resolve `wz/WZNavV1/<mapId>.nav`.
4. If file exists, load through `WZNavV1Codec`.
5. Validate loaded metadata against requested map ID, geometry source map ID, movement profile version, and graph builder version.
6. If file does not exist or metadata is incompatible, parse geometry, build graph, write `.nav`, write optional `.debug.txt`, cache graph in memory.
7. Return immutable graph.

Concurrency:

- Avoid building the same map graph multiple times under concurrent requests.
- Use `computeIfAbsent` or per-map lock.
- Ensure returned graphs are immutable or treated as read-only.

## Build-On-Miss Policy

V1 policy:

- Build missing cache files on demand.
- Log build time and counts.
- If write fails, still return the in-memory graph if build succeeded.
- If load fails due corrupt file, ignore or move aside the bad file, rebuild once, then fail if rebuild fails.

Later policy:

- Add config for strict mode.
- Add source hash mismatch detection.
- Add all-map prebuild CLI.

## Source Metadata

V1 can include lightweight metadata:

- requested map ID
- geometry source map ID if `info/link` is used
- graph builder version
- movement profile version

Optional now:

- source XML file last modified time
- source XML size
- SHA-256 hash

Recommendation:

- Include version fields now.
- Add robust source hash later if needed.

## Integration Points

- `NavigationManager` depends on:
  - `MapGeometryParser`
  - `MapNavGraphBuilder`
  - `WZNavV1Codec`
- Runtime monster path queries depend on:
  - `NavigationManager.getGraph(mapId)`

Do not make `MapleMap` own or store the graph.

## Validation On `104040000`

Test/dev harness should verify using a temporary cache root or injected path resolver:

- Start with no `104040000.nav` in the temporary cache root.
- Call `NavigationManager.getGraph(104040000)`.
- File is created under the temporary cache root.
- Graph is returned.
- Clear in-memory cache.
- Call `getGraph(104040000)` again.
- Graph loads from file.
- Loaded graph has same node/edge counts as built graph.

Manual runtime validation may use the real `wz/WZNavV1` directory, but automated tests should not mutate it.

## Test Instructions

Add JUnit tests under:

```text
Cosmic/src/test/java/server/maps/nav
```

Recommended test classes:

- `WZNavV1CodecTest`
- `NavigationManagerTest`

Required test coverage:

- Pure unit test: `WZNavV1Codec` round-trips a small hand-built graph with all supported node kinds and edge types.
- Pure unit test: codec rejects bad magic, unsupported version, truncated files, and unknown enum IDs with clear failures.
- Pure unit test: round-trip preserves node IDs, coordinates, foothold IDs, climbable IDs, edge endpoints, edge type, source geometry ID, and edge cost within a small floating-point tolerance.
- Cache test: `NavigationManager.getGraph(mapId)` returns an in-memory cached graph on the second call without rebuilding.
- Cache test: missing `.nav` triggers build-on-miss and writes the file.
- Cache test: corrupt `.nav` is ignored or replaced by one rebuild attempt; it must not silently return an invalid graph.
- Concurrency test: concurrent `getGraph` calls for the same map build or load the graph once.
- WZ-backed smoke test: using map `104040000`, build/load through a temporary cache root and compare built vs loaded graph invariants.

Use JUnit `@TempDir` or an injectable cache path resolver for cache-file tests. Do not write test artifacts into the real `Cosmic/wz/WZNavV1` directory unless the test explicitly cleans them up.

Run from `Cosmic`:

```text
mvn test -Dtest=WZNavV1CodecTest,NavigationManagerTest
```

## Acceptance Criteria

- Missing nav files are built server-side.
- Existing nav files are loaded server-side.
- `WZNavV1` files live under active WZ root.
- In-memory cache avoids repeated disk reads.
- Corrupt or failed cache reads do not silently return invalid graphs.
- Codec round-trip tests prove graph persistence preserves graph structure.
- Cache tests use temporary files or an injected cache path resolver.
- Concurrent load/build behavior is tested for same-map requests.
- Tests do not require a live server or client.
- No client changes.

## Implementation Order

1. Add `WZNavV1Codec`.
2. Add `NavigationManager`.
3. Add cache path resolver.
4. Add build-on-miss flow.
5. Add optional debug file writer.
6. Add tests/dev harness for cache build/load on `104040000`.
