# AutoBattle 014 - Monster Target Path Queries

## Scope

Add the first runtime-facing path query layer for AutoBattle: path from a `client.Character`'s current server-known position to a reachable `server.life.Monster` attack position on the same map.

This phase consumes `NavigationManager`, `NavGraph`, and A* pathfinding from phases `011` through `013`.

## Deliverables

- `TargetResolver`
- `AttackProfile`
- `MonsterPathQueryService`
- Query APIs:
  - path to a specific monster
  - path to nearest reachable monster
- Optional narrow snapshot/adaptor types for tests if direct `Character` or `Monster` construction is too heavy.
- Tests or dev harness using map `104040000`.

## Non-Goals

- No actual character movement.
- No combat execution.
- No skill selection.
- No job/class attack profile generation.
- No monster hitbox parsing.
- No portal or map-change routing.
- No client changes.

## Runtime Query Shape

Primary V1 APIs:

```java
public MonsterPathResult findPathToMonster(client.Character chr, server.life.Monster monster);

public MonsterPathResult findPathToNearestReachableMonster(client.Character chr);
```

`MonsterPathResult` should include:

- status enum such as `SUCCESS`, `NO_MONSTERS`, `NO_ALIVE_MONSTERS`, `NAV_GRAPH_UNAVAILABLE`, `START_UNPROJECTABLE`, `MONSTER_UNPROJECTABLE`, `NO_REACHABLE_TARGET`, and `SEARCH_FAILED`
- selected monster object ID
- monster ID
- target attack point
- path result
- total estimated cost

Use `Optional<MonsterPathResult>` only for an additional convenience API that intentionally hides failure reasons. The primary service should return structured failure status rather than `Optional.empty`.

## Attack Profile

V1 default profile:

```java
public final class AttackProfile {
    int preferredRangeX;
    int minRangeX;
    int maxRangeX;
    int verticalTolerance;
    boolean requireSameFoothold;
}
```

Initial defaults:

- Simple melee-ish or close-range attack profile.
- Generate candidate points left and right of the monster.
- Prefer same foothold.

Future:

- Build `AttackProfile` from class/job/skill.
- Use mob hitboxes.
- Use skill hitbox and vertical range.

## Target Candidate Generation

For a monster:

1. Read monster current position.
2. Project monster position to nearest non-wall foothold in the nav graph/geometry.
3. Generate left and right target points:
   - `monsterX - preferredRangeX`
   - `monsterX + preferredRangeX`
   - y from the foothold at candidate x
4. Reject candidate if:
   - candidate x is outside foothold range
   - candidate is off-map
   - candidate violates vertical tolerance
   - candidate cannot project to graph
5. Pathfind from character position to each candidate.
6. Pick cheapest reachable candidate.

Important:

- Do not path to the monster's exact point unless no candidate is available.
- Do not choose by Euclidean distance alone.

## Nearest Reachable Monster Selection

Algorithm:

1. Get current map from character.
2. Get current monsters on map. In this codebase `MapleMap.getMonsters()` returns `List<MapObject>`, so cast only after confirming `MapObjectType.MONSTER`, or adapt monsters into a narrow snapshot type.
3. Filter:
   - alive monsters only
   - exclude `monster.isFake()` unless explicitly allowed
   - same map only
   - optionally within reasonable scan limit
4. For each monster:
   - generate attack candidates
   - pathfind to cheapest candidate
   - discard unreachable
5. Select lowest path cost.

Tie breakers:

1. lower path cost
2. lower Euclidean distance
3. lower monster object ID for deterministic behavior

## Integration With Cache

For every query:

1. `mapId = chr.getMapId()`
2. `NavGraph graph = NavigationManager.getGraph(mapId)`
3. Use current character position as dynamic start.
4. Use target resolver to create dynamic target candidates.
5. Run A*.

Do not store per-character query state in the static graph.

## Failure Cases

Return structured unreachable results for:

- no monsters on map
- no alive monsters
- nav graph unavailable
- character cannot project to graph
- monster cannot project to graph
- all target candidates unreachable
- graph search fails

Do not return null. Return `MonsterPathResult` with a failure status, or use `Optional.empty` only from an explicitly documented convenience wrapper.

## Debug Output

For dev logging or later GM command:

- character map ID
- character position
- number of candidate monsters
- selected monster object ID and monster ID
- attack candidate count
- selected attack point
- path cost
- path step count
- failure reason when unreachable

Do not spam logs from every normal query by default.

## Validation On `104040000`

Test/dev harness should verify:

- Graph is loaded or built for `104040000`.
- Character-like start position can path to a synthetic monster-like position on a reachable foothold.
- Nearest reachable selection ignores unreachable synthetic monsters.
- Chosen path result contains typed steps.
- Empty monster list returns a clean no-target result.

If runtime tests use real `Monster` and `Character`, keep them narrow and avoid requiring a full live server where possible.

## Test Instructions

Add JUnit tests under:

```text
Cosmic/src/test/java/server/maps/nav
```

Recommended test classes:

- `AttackProfileTest`
- `TargetResolverTest`
- `MonsterPathQueryServiceTest`

Required test coverage:

- Pure unit test: default `AttackProfile` generates left and right candidate points at the configured preferred range.
- Pure unit test: target candidates outside foothold bounds, outside map bounds, or outside vertical tolerance are rejected.
- Pure unit test: target resolution prefers same-foothold candidates when both sides are reachable.
- Pure unit test: target resolution chooses the cheapest reachable candidate, not the nearest Euclidean candidate.
- Pure unit test: nearest monster selection skips dead, fake/disallowed, wrong-map, or unreachable monsters.
- Pure unit test: tie breaking is deterministic by path cost, Euclidean distance, then monster object ID.
- Pure unit test: all documented failure cases return structured `MonsterPathResult` statuses, never accidental `null`.
- WZ-backed smoke test: use graph/cache for `104040000` with synthetic character and monster positions to produce a typed `PathResult`.

Prefer minimal test doubles or snapshot objects for character and monster state. If the concrete `Character` or `Monster` classes are too heavy for unit tests, introduce a narrow query input type or adapter so tests can run without a live server, database, channel, or client.

Run from `Cosmic`:

```text
mvn test -Dtest=AttackProfileTest,TargetResolverTest,MonsterPathQueryServiceTest
```

## Acceptance Criteria

- A character position can be routed to a monster-derived attack position.
- Nearest reachable monster selection is path-cost based.
- Unreachable monsters are skipped.
- Result includes selected monster and target point.
- Target candidate generation has unit coverage for left/right candidates, rejection rules, and same-foothold preference.
- Monster selection has unit coverage for unreachable monsters and deterministic tie breaking.
- Failure cases are tested and return structured `MonsterPathResult` statuses.
- Tests use fakes, snapshots, or adapters where needed instead of requiring a live server session.
- No movement or attack execution happens in this phase.
- No client changes.

## Implementation Order

1. Add `AttackProfile`.
2. Add `MonsterPathResult`.
3. Add `TargetResolver`.
4. Add `MonsterPathQueryService`.
5. Wire service to `NavigationManager`.
6. Add synthetic tests/dev harness on `104040000`.
7. Add optional debug output helper.
