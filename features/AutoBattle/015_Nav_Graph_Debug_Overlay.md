# AutoBattle 015 - Nav Graph Debug Overlay

## Scope

Add a GM-only, in-game visualization of the current map's static navigation graph.

The server remains authoritative for graph construction and caching. When a GM enables the overlay, the server serializes the graph already produced by phases `011` through `013` and sends it privately to the matching custom `kaentake` client. The client renders only the visible edge segments in field coordinates.

This phase is a static graph inspector. It establishes the transport and rendering foundation that a later phase can reuse for live `014` path-query visualization.

## Confirmed Decisions

- Target client: the repository's `kaentake` GMS v83 launcher/injector.
- Supported executable: one exact GMS v83 client build.
- Changes: Java server and native `kaentake` client changes are required.
- Access: GM level 5 only.
- Content: static graph only.
- Presentation: minimal colored edges by type, without labels, arrows, filters, mouse inspection, or a status panel.
- Layering: above terrain and below normal UI.
- Rendering: viewport-clipped.
- Map changes: automatically transmit and display the destination map graph while enabled.
- Persistence: overlay state resets on disconnect or client restart.
- Privacy: packets go only to the requesting GM.
- `reload`: retransmit the current in-memory graph without clearing or rebuilding the cache.
- Initial validation map: `104040000` at the currently configured `kaentake` resolution.
- Performance: no visible FPS regression, bounded packets, and no per-frame allocation in the steady-state renderer.
- Deliverables include source, tests, build instructions, and deployable server/client artifacts.

## Why Client Changes Are Required

The stock v83 client has no packet or rendering facility for arbitrary navigation edges. A server-only implementation could export an external image or text file, but it cannot draw a world-aligned overlay inside the game.

V1 therefore uses one private server-to-client opcode intercepted by `kaentake` before the stock packet dispatcher sees it. A matching `kaentake` build is mandatory when the command is used.

## Deliverables

Server:

- GM5 `!navdebug` command.
- Per-client, non-persistent overlay state.
- Shared runtime access to `NavigationManager`.
- Bounded, chunked nav-debug packet encoder.
- Automatic graph transmission after map transition completion.
- Unit and integration tests for command state, protocol encoding, chunking, and map-change behavior.

Client:

- Bounds-checked `CInPacket` decode helpers required by the custom handler.
- Hook that consumes the nav-debug opcode before stock dispatch.
- Transactional graph receiver with strict validation and memory limits.
- Viewport-clipped edge renderer on a field-space debug layer.
- Cleanup on disable, field replacement, disconnect, and client shutdown.
- Native protocol, clipping, and transaction tests that do not require a running game.

Packaging and documentation:

- Server build/test commands.
- `kaentake` Win32 Release build/test commands.
- Exact output files to deploy beside the v83 client.
- Manual validation checklist for map `104040000`.

## Non-Goals

- No live path, character projection, target candidate, selected monster, or attack-point visualization.
- No AutoBattle movement or combat behavior.
- No node markers, node IDs, edge costs, direction arrows, legend, status panel, filters, hotkeys, or UI controls.
- No mouse interaction.
- No overlay persistence across sessions.
- No graph rebuild from `!navdebug reload`.
- No client-side parsing of `.nav` files.
- No graph generation from client WZ data.
- No support for unmodified clients or other MapleStory versions.
- No capability handshake or client acknowledgement in V1.
- No compression in V1.

## User Workflow

Commands:

```text
!navdebug on
!navdebug off
!navdebug status
!navdebug reload
```

Behavior:

- `on`: enable the session flag and asynchronously load or build the current map graph through `NavigationManager`; transmit it when ready.
- `off`: clear the session flag and send `CLEAR` so the client immediately removes graph data and its render layer.
- `status`: report enabled/disabled state, current map ID, and whether a transfer is pending. This is a chat response only, not a permanent overlay panel.
- `reload`: retransmit the graph currently held in the in-memory cache. It must not call `clearMap`, delete a `.nav` file, parse WZ data, or rebuild the graph. If no in-memory graph exists, report that there is nothing to retransmit.

Invalid syntax returns the command list. Repeating `on` retransmits the current graph; repeating `off` is harmless.

## Runtime Flow

1. A GM runs `!navdebug on`.
2. The server records enabled state on that `Client` instance.
3. `NavGraphDebugService` obtains `NavigationManager.getGraph(currentMapId)` away from the channel I/O thread.
4. Before sending, the service verifies that the client is still connected, enabled, and on the same map.
5. The server sends one `BEGIN`, bounded node and edge chunks, then `COMMIT` to that client only.
6. `kaentake` intercepts the custom opcode, validates the transaction, and builds a staging graph.
7. `COMMIT` atomically replaces the displayed graph when all declared records are present and valid.
8. The renderer creates or updates the field-space overlay and draws only edges intersecting the current viewport.
9. After a map change, `PlayerMapTransitionHandler` schedules a fresh transfer only after the client reports that the destination field has loaded.
10. `off`, disconnect, field replacement, or malformed transfer clears staging data; `off` also clears the committed graph.

## Server Design

### Runtime Navigation Manager

There is currently no shared production instance of `NavigationManager`. Add a lazily initialized runtime accessor while preserving its injectable constructors for tests, for example:

```java
NavigationManager.getInstance()
```

Add a read-only cache lookup for retransmission:

```java
Optional<NavGraph> getCachedGraph(int mapId)
```

`getCachedGraph` must not load, parse, build, or mutate cache state.

### Session State

Store a small transient state object on `Client`:

```text
enabled
pending map ID
latest transfer ID
```

The state belongs to the connection and is never saved to the database. Disconnect naturally discards it. A monotonically increasing transfer ID prevents a late asynchronous result for an old map from replacing a newer transfer.

### Service

Introduce `NavGraphDebugService` to own:

- Enable, disable, status, reload, and map-transition operations.
- A bounded low-concurrency executor for graph load/build and packet preparation.
- Revalidation of connection, enabled state, map ID, and transfer ID before sending.
- Packet chunking and private delivery.
- Clear error messages for graph build/load failure.

The service must not broadcast packets and must not retain disconnected `Client` references.

### Command

Add `NavDebugCommand` under `client.command.commands.gm5` and register `navdebug` at GM level 5 in `CommandsExecutor`.

Authorization remains server-side even though only the custom client understands the response packet.

### Map Transition Integration

Call the service from `PlayerMapTransitionHandler` immediately after `setMapTransitionComplete()`. This point confirms that the destination field exists client-side and avoids sending graph chunks before the stock `SET_FIELD` flow finishes.

The map-transition path uses normal `getGraph(mapId)` behavior, including build-on-miss. `reload` is the only operation constrained to `getCachedGraph(mapId)`.

## Wire Protocol V1

Reserve one unused send opcode after validating it against the exact v83 client and server opcode tables. The expected candidate is `NAV_GRAPH_DEBUG = 0x167`, immediately after the current highest declared opcode `0x166`.

All values use the Maple packet writer's normal little-endian representation. Every packet starts with:

```text
u8 protocolVersion = 1
u8 messageType
i32 transferId
```

Message types:

```text
CLEAR  = 0
BEGIN  = 1
NODES  = 2
EDGES  = 3
COMMIT = 4
```

Payloads:

```text
CLEAR
  i32 mapId

BEGIN
  i32 mapId
  i32 nodeCount
  i32 edgeCount

NODES
  i32 mapId
  u16 chunkIndex
  u16 recordCount
  repeated recordCount times:
    i32 nodeId
    i32 x
    i32 y

EDGES
  i32 mapId
  u16 chunkIndex
  u16 recordCount
  repeated recordCount times:
    i32 fromNodeId
    i32 toNodeId
    u8 edgeType

COMMIT
  i32 mapId
```

Coordinates are rounded to signed integer pixels at the serialization boundary. Reject non-finite or out-of-range values rather than truncating them silently. Costs, source geometry IDs, foothold IDs, climbable IDs, and node kinds are omitted because V1 does not render them.

Stable edge type wire IDs:

```text
0 WALK
1 CLIMB
2 DROP
3 JUMP
4 TEMP_CONNECTOR
```

Do not serialize Java enum ordinals directly. Define and test explicit conversion functions on both sides.

### Transfer Rules

- Cap each encoded packet payload at 24 KiB.
- Send nodes before edges.
- Preserve deterministic graph order from `NavGraph.nodes()` and `NavGraph.edges()`.
- The client stages records until `COMMIT`; partially received data is never rendered.
- A new `BEGIN` invalidates any older staging transaction.
- `COMMIT` succeeds only when map ID, transfer ID, node count, edge count, unique node IDs, and edge endpoint references all validate.
- The client rejects duplicate chunk indexes and duplicate node IDs.
- Client safety limits: at most 200,000 nodes, 500,000 edges, and 16 MiB total staging memory.
- Unknown versions, message types, or edge types discard the transaction without calling the stock handler.
- Normal channel packet ordering is expected, but transfer and chunk identifiers still make corruption detectable.

## Client Packet Hook

Add `Decode1`, `Decode2`, `Decode4`, and remaining-byte checks to `CInPacket`. Every decode must fail closed before advancing beyond `m_uDataLen`.

Hook the exact v83 `CStage::OnPacket` entry point. The hook must:

1. Check for `NAV_GRAPH_DEBUG`.
2. Route it to `NavGraphDebugOverlay::OnPacket` and return without invoking the original dispatcher.
3. Forward every other opcode unchanged.

The hook address and calling convention must be verified against the supported executable before implementation is considered complete. Do not route the custom opcode into the stock `CField::OnPacket` switch.

## Client Graph Model

The committed client model contains only:

```text
map ID
node ID -> integer point
edge list: from index, to index, edge type, precomputed bounds
spatial viewport index
```

Resolve edge node IDs to compact vector indexes at commit time. Precompute each edge's axis-aligned bounds and a coarse spatial index once. The render path must use reusable buffers and perform no heap allocation per frame.

Staging and committed models are separate. A failed transfer leaves the previously committed graph untouched unless the field has changed, in which case the old graph stays hidden.

## Rendering

Create a transparent screen-sized `IWzCanvas` attached to an `IWzGr2DLayer` whose z-order is above terrain and below normal UI. The layer must be field-owned or field-origin-relative so it is destroyed or detached safely when the stage changes.

Rendering rules:

- Draw one-pixel, partially transparent lines.
- No labels, node dots, arrows, legend, border, or background panel.
- Clip line segments to the viewport before rasterization.
- Query only spatial buckets intersecting the viewport.
- Redraw when a graph commits, the viewport/camera origin changes, the resolution changes, or the layer is recreated.
- Do not rebuild graph indexes or allocate memory during ordinary camera movement.
- Hide the layer whenever the committed graph map ID does not match the active field.

Initial palette:

```text
WALK           green
CLIMB          cyan
DROP           orange
JUMP           magenta
TEMP_CONNECTOR light gray
```

Use fixed ARGB constants with enough transparency to preserve map readability. The exact constants may be tuned during visual validation, but edge types must remain clearly distinguishable.

The first native implementation task is a small rendering spike that verifies the exact field camera origin and layer z-order on `104040000`. Keep those addresses and coordinate transforms isolated in the `wvs` wrappers rather than scattering raw offsets through the overlay code.

## Lifecycle and Failure Behavior

- `on`: old staging data is discarded; committed data is replaced only after successful commit.
- `off`: server sends `CLEAR`; client releases staging, committed graph, spatial index, canvas, and layer.
- Map transition: old graph is immediately hidden on stage replacement. The server sends the destination graph after transition completion.
- Disconnect/client exit: client-owned objects are released and server state disappears with `Client`.
- Server graph failure: send a private chat error and keep the session enabled so the next map transition or explicit `on` can retry.
- Malformed packet: log in the native debug build, discard the staging transaction, and do not crash or call the stock handler.
- Missing custom client: unsupported. Document that invoking `!navdebug on` requires the matching `kaentake` DLL because a stock client may reject the custom opcode.

## Security and Operational Limits

- Register the command at GM level 5 and verify the level in normal command dispatch.
- Never broadcast nav-debug packets.
- Never accept graph data, dimensions, colors, or memory limits from the client.
- Keep the feature disabled until explicitly enabled per connection.
- Keep graph loading and packet construction off the channel I/O thread.
- Cancel results logically through map and transfer ID checks; a stale worker result must not send packets.
- Log enable, disable, map transfer, graph counts, byte counts, and failures at debug/info level without logging every rendered frame.

## Expected Files

Server additions or changes:

```text
Cosmic/src/main/java/client/Client.java
Cosmic/src/main/java/client/command/CommandsExecutor.java
Cosmic/src/main/java/client/command/commands/gm5/NavDebugCommand.java
Cosmic/src/main/java/net/opcodes/SendOpcode.java
Cosmic/src/main/java/net/server/channel/handlers/PlayerMapTransitionHandler.java
Cosmic/src/main/java/server/maps/nav/NavigationManager.java
Cosmic/src/main/java/server/maps/nav/debug/NavGraphDebugPackets.java
Cosmic/src/main/java/server/maps/nav/debug/NavGraphDebugService.java
Cosmic/src/main/java/server/maps/nav/debug/NavGraphDebugState.java
```

Client additions or changes:

```text
kaentake/src/CMakeLists.txt
kaentake/src/navdebug.cpp
kaentake/src/navdebug.h
kaentake/src/wvs/packet.h
kaentake/src/wvs/stage.h
```

Exact filenames may follow a stronger existing local convention discovered during implementation, but responsibilities should remain separated as above.

## Automated Tests

Server tests:

- Explicit wire IDs remain stable for every `NavEdgeType`.
- Node coordinates round predictably and invalid coordinates fail clearly.
- Empty, single-chunk, and multi-chunk graphs encode correctly.
- No packet exceeds the 24 KiB payload limit.
- Transfer order is `BEGIN`, all `NODES`, all `EDGES`, `COMMIT`.
- `reload` reads only `getCachedGraph` and never builds or clears a graph.
- Enable/disable/repeated-enable state transitions are deterministic.
- Stale asynchronous map or transfer results are not sent.
- Map transition schedules a graph only for an enabled GM session.
- Packets are sent only to the requesting client.
- Non-GM command access remains rejected by the command framework.

Native tests should isolate protocol and geometry logic from Maple COM objects and cover:

- Valid fixed V1 packet fixtures shared with the Java protocol specification.
- Truncated packets and out-of-bounds reads.
- Unknown protocol versions, message types, and edge types.
- Duplicate chunks and nodes.
- Missing records and unknown edge endpoints at commit.
- Memory and record-count limits.
- Atomic replacement of committed graphs.
- Viewport line clipping at all four boundaries.
- Spatial lookup returns every visible edge without duplicates.
- Disable and field-change cleanup.
- The steady-state visibility query reuses allocated storage.

Add a small native test executable and CTest registration for pure `navdebug` components; it must not launch MapleStory.

## Manual Validation On `104040000`

1. Build and start the Cosmic server with WZ data available.
2. Build and install the matching Win32 Release `kaentake` launcher and DLL.
3. Log in as a GM5 character and warp to `104040000`.
4. Run `!navdebug on`.
5. Confirm walk, climb, drop, jump, and any temporary connector edges use distinct colors.
6. Move through the map and confirm edges stay aligned with terrain while the camera moves.
7. Confirm no overlay pixels appear over normal UI windows.
8. Confirm off-screen graph regions are not drawn.
9. Run `!navdebug reload` and confirm the graph is retransmitted without a cache rebuild log or `.nav` rewrite.
10. Change maps and confirm the old graph disappears, then the destination graph appears automatically after loading.
11. Run `!navdebug off` and confirm the overlay and native graph memory are released.
12. Relog and confirm the overlay starts disabled.
13. Compare FPS and frame pacing before and after enabling while moving the camera; there must be no visible regression.
14. Verify another player on the same map receives no nav-debug packets or overlay.

## Build and Packaging

Server:

```text
cd Cosmic
mvn test -Dtest=NavGraphDebugPacketsTest,NavGraphDebugServiceTest
mvn package
```

Client prerequisites:

```text
cd kaentake
git submodule update --init --recursive
cmake --preset release-win32
cmake --build --preset release-win32
ctest --test-dir build -C Release --output-on-failure
```

Package the resulting `Kaentake.exe`, `Kaentake.dll`, and `Custom.wz` from the Release output with the exact supported v83 client. Include any runtime dependency already required by the existing `kaentake` release process.

Document the supported client executable checksum and selected custom opcode in the release notes. Server and client artifacts must be versioned and deployed together.

## Acceptance Criteria

- A GM5 user can enable, disable, query, and retransmit the static graph overlay with `!navdebug`.
- Enabling sends the current authoritative server graph privately to that GM.
- Graph packets are versioned, bounded to 24 KiB, chunked, and transactionally committed.
- The matching `kaentake` client consumes the custom opcode without passing it to stock dispatch.
- The overlay displays edge types in distinct minimal colors on map `104040000`.
- Edges remain aligned while the camera moves at the configured `kaentake` resolution.
- Only viewport-intersecting edges are rasterized.
- The overlay is above terrain and below normal UI.
- Map changes hide old data and automatically request the new static graph after transition completion.
- `reload` retransmits only the in-memory graph and never rebuilds or invalidates cache data.
- Overlay state does not survive disconnect or restart.
- Other clients receive no packets.
- Malformed or partial transfers cannot crash the client or replace a valid committed graph.
- The steady-state renderer allocates no memory per frame and causes no visible FPS regression.
- Java and native automated tests pass.
- Server and Win32 Release client artifacts can be built and packaged from documented commands.

## Implementation Order

1. Verify the supported v83 executable, `CStage::OnPacket` hook address, field camera origin, layer z-order, and availability of opcode `0x167`.
2. Freeze the V1 wire constants and add matching Java/native protocol fixtures.
3. Add shared `NavigationManager` access and non-loading cache lookup.
4. Implement server state, packet encoding, chunking, and service tests.
5. Add the GM5 command and private enable/disable/status/reload flow.
6. Integrate automatic resend after map transition completion.
7. Add bounds-checked native packet decoding and custom opcode interception.
8. Implement transactional client graph staging and validation.
9. Complete the camera/layer rendering spike on `104040000`.
10. Add the viewport index, clipping, reusable render buffers, and final palette.
11. Add native pure-component tests and CTest wiring.
12. Run server tests, native tests, and the manual validation checklist.
13. Produce matched server and `kaentake` Release artifacts with checksum and deployment notes.

## Future Extension

A later feature may reuse this transport and overlay layer for live `014` query data: character projection, candidate attack points, selected target, and final path. Those records should use a separate message subtype or opcode and must not change the static graph V1 contract.

## Implemented Protocol Clarifications

- The 24 KiB limit applies to the complete Maple packet, including its two-byte send opcode. This is stricter than interpreting the limit as only the custom message body.
- The selected send opcode is `0x167`.
- The supported client executable has SHA-256 `7FA7E956D45119EB5910B67CFD4ECE16D7E7C8EF40E176502CF791EC1E0880FE` and is 9,920,523 bytes. The companion client repository stores it as `HeavenMS-localhost-WINDOW.exe`; Kaentake deployment names it `MapleStory.exe`.
- Kaentake resolves the active stage's exact `INetMsgHandler::OnPacket` target from its vtable and logs the resolved address in debug builds instead of introducing another scattered raw function constant.
