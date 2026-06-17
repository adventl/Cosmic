# Autoloot Feature Request and Implementation Plan

## Feature request

Add a player-facing `@autoloot` command that lets each character choose how ground loot is collected.

Supported modes:

- `@autoloot off`: disables server-side autoloot. Players continue to loot manually with the loot key, and pets continue to use the existing pet loot path.
- `@autoloot auto`: automatically loots nearby items as if the character were repeatedly pressing the loot key.
- `@autoloot vac`: automatically loots eligible items anywhere on the current map, regardless of item position.

The feature must preserve existing loot rules:

- Drop ownership and party ownership are still enforced by `MapItem.canBePickedBy`.
- Quest item visibility and need checks still run through `Character.needQuestItem`.
- Meso split, NX cards, consume-on-pickup items, scripted items, inventory-space checks, and pickup-restricted items still run through `Character.pickupItem`.
- Map item locking and removal still run through `MapleMap.pickItemDrop`.

## Existing pickup flow

```mermaid
sequenceDiagram
    participant Client
    participant Manual as ItemPickupHandler
    participant Pet as PetLootHandler
    participant Character
    participant Drop as MapItem
    participant Inventory as InventoryManipulator
    participant Map as MapleMap

    Client->>Manual: ITEM_PICKUP oid
    Manual->>Manual: reject if pickup packet is far away
    Manual->>Character: pickupItem(drop)

    Client->>Pet: PET_LOOT pet, oid
    Pet->>Pet: validate pet item skills and ignore list
    Pet->>Character: pickupItem(drop, petIndex)

    Character->>Drop: age and ownership checks
    Character->>Drop: lockItem()
    Character->>Inventory: checkSpace / addFromDrop
    Character->>Character: gain meso, NX, consume effect, or scripted item
    Character->>Map: pickItemDrop(remove packet, drop)
    Map->>Client: REMOVE_ITEM_FROM_MAP
    Map->>Drop: mark picked up and unregister
    Character->>Drop: unlockItem()
```

## New autoloot flow

```mermaid
flowchart TD
    A["@autoloot off|auto|vac"] --> B["Set Character.autoLootMode"]
    B --> C["Normal character save persists the mode"]
    D["MOVE_PLAYER packet"] --> E["MovePlayerHandler updates and broadcasts movement"]
    E --> F["MapleMap.runAutoLoot(player)"]
    F --> G{"Mode"}
    G -- "auto" --> H["Find item drops in AUTOLOOT_RANGE"]
    G -- "vac" --> I["Find item drops map-wide"]
    G -- "off" --> M["Return"]
    H --> J["Sort nearest first"]
    I --> J
    J --> K["Character.pickupItem(drop)"]
    K --> L["Existing ownership, quest, inventory, and removal rules apply"]
```

## Implementation plan

1. Add `client.AutoLootMode` with persisted ids for `OFF`, `AUTO`, and `VAC`.
2. Add `Character.autoLootMode`, getter/setter methods, and load/save it alongside other scalar character options.
3. Add `characters.autoloot TINYINT NOT NULL DEFAULT 0` for fresh schemas and a Liquibase extension changeset for existing databases.
4. Add `@autoloot` as a rank 0 command.
5. Add map-level scanning to `MapleMap` and trigger it from `MovePlayerHandler` after movement is processed.
6. Add `AUTOLOOT_RANGE` as the pixel radius for `auto` mode.
7. Keep all item granting and map removal inside `Character.pickupItem` and `MapleMap.pickItemDrop`.

## Implementation options considered

### Option A: Map-level periodic scanner

Run autoloot from the existing active-map timer, find eligible drops for each enabled player, and call `Character.pickupItem`.

This keeps the work close to map state, uses the current item object registry, and preserves the existing pickup path. It was replaced by the movement-triggered approach to reduce standing-still inventory interference.

### Option B: Per-character scheduled task

Start a repeating task when a character enables autoloot and cancel it when they disable autoloot, change maps, or disconnect.

This gives each player an isolated timer, but it adds more lifecycle cleanup paths and creates more scheduled jobs on busy channels.

### Option C: Synthetic loot-key handling

Create a server-side helper that mimics the item pickup packet handler by selecting one nearby item and sending it through the manual pickup path repeatedly.

This most closely models pressing the loot key, but it would still need map scanning and would be less direct than calling the shared `Character.pickupItem` method.

### Option D: Extend `@loot` or `ForceVacCommand`

Reuse an existing command that gathers drops across a map.

This was not used because command-style looting can drift from normal pickup behavior. The autoloot feature should always respect the same ownership, quest, inventory, and map-removal rules as manual pickup.

### Option E: Movement-triggered scanner

Run the autoloot scan from `MovePlayerHandler` after the character's movement has been applied and broadcast.

This is the implemented approach. It is intentionally naive: it does not debounce movement packets, does not cap items per movement, and does not pause around inventory interactions.

## Persistence pattern

Character options in this codebase are usually stored as scalar columns on the `characters` table. They are loaded in `Character.loadCharFromDB` from the character result set and saved in the large `UPDATE characters SET ...` statement inside the character save flow.

`autoloot` follows that same pattern:

- Liquibase adds `characters.autoloot TINYINT NOT NULL DEFAULT 0` through an extension changeset.
- `0`, `1`, and `2` map to `off`, `auto`, and `vac` through `AutoLootMode`.

## Operational notes

- `vac` ignores position only. It does not bypass owner, quest, inventory, or pickup delay rules.
- Autoloot runs after player movement. In `vac` mode, every eligible drop on the map is attempted after each movement packet.
- The implementation intentionally does not reuse `ForceVacCommand`, because that command manually grants rewards and can drift from the real pickup path.
