# Movable: specification

Movable is a Paper plugin that turns player-built block structures into vehicles: cars, boats,
submarines, airships, helicopters, planes and trains.

- **Server:** Paper 26.3 (stable line; also tested on the 26.4.1 beta), Java 25. Vanilla clients, no resource pack, no client mod.
- **Status words used below:** **M1** is in the first release. **M2**/**M3** are planned and not implemented.

## 1. The idea

Movecraft-style plugins move a craft by rewriting every one of its blocks in the world on each step.
The cost grows with craft size times speed, motion is in whole-block jumps, and turns are 90 degrees.

Movable keeps a craft in one of two forms:

| Form | What it is | Cost |
|---|---|---|
| **Docked** | Ordinary blocks in the world. Build on it, open its chests, break it. | None |
| **Active** | The blocks are lifted out of the world and shown as block display entities. | See section 6 |

Changing form touches each block once. Moving touches no blocks at all, so there are no block updates,
no relighting and no chunk resends while driving, and a craft can face any angle and move by fractions
of a block.

```
            right-click helm                  pilot leaves / clicks helm
 DOCKED ----------------------> ACTIVE ------------------------------------> DOCKED
   ^    detect, check, lift            find a clear spot, snap to grid, place    |
   |                                         | no clear spot                     |
   +----------- /movable recall ---------- STOWED (saved on disk, not lost) <----+
```

### Why it is cheap

1. **One root entity.** Every visual block rides a single invisible root, all at the same point, each with
   its own fixed offset. They ride in groups of 48 on invisible carriers, because the server's own cost
   grows with the square of a vehicle's passenger count. The client moves passengers itself, so driving straight sends
   **one** movement packet per viewer whatever the size of the craft.
2. **Rotation is an entity turn.** Because the offsets are relative to the root, turning a display
   swings it round the craft's pivot. A turn costs one small rotation packet per visible block, and big
   crafts turn at a lower update rate, smoothed by the client.
3. **Only the skin is shown.** A block enclosed on all six sides by opaque cubes gets no entity.
4. **Only the skin collides.** Terrain checks use exposed blocks only.
5. **Heavy work is spread out.** Detecting, lifting and placing run under one shared per-tick time
   budget, so a large ship takes several ticks to launch instead of freezing the server.
6. **Chunks are never loaded synchronously.** A moving craft asks for the chunks ahead of it in the
   background. If it still gets there first it waits, keeping its speed and throttle, and carries on by itself.
7. **Standing still is cheap, docked is free.** An active craft that is not moving skips physics and sends
   nothing. The server still ticks its display entities, so unpiloted crafts dock themselves.

## 2. Features

### Building and launching (M1)
- Build anything, put a sign on it with `[Movable]` on line 1 and a type on line 2, optionally a name on line 3.
- The sign is the **helm**. Forward is the direction you look when reading it.
- Right-click the helm: the craft is detected, checked against its type, lifted, and you are at the controls.
- Detection spreads through touching blocks, and stops at natural terrain, liquids and rails.
- **Ground guard:** a car parked on a concrete road does not pick up the road (section 4).
- **Crafts remember their own blocks.** After the first launch the exact block list is saved, so mooring
  against a wooden pier does not fuse the pier to the ship. `/movable refit` rescans after building work.
- `/movable inspect` outlines what would be picked up, without launching.

### Driving (M1)

| Key | Car, boat | Train | Airship, helicopter, submarine | Plane |
|---|---|---|---|---|
| W / S | accelerate / brake, reverse | throttle lever up / down | throttle lever up / down | throttle lever up / down |
| A / D | steer | (follows track) | turn | turn |
| Space | handbrake | brake | rise | nose up |
| Sprint | | | descend | nose down |
| Sneak | leave the controls | leave | leave | leave |

- A **throttle lever** stays where you leave it, so long trips need no held key. It catches at neutral:
  release and press again to go past it.
- HUD on the action bar: speed, throttle, altitude, heading and fuel.
- Sneaking off a moving craft needs a second sneak within two seconds. Teleports take a player off at once.

### Vehicle behaviour (M1)

| Drive | Rules |
|---|---|
| `LAND` | Gravity, follows terrain, climbs a set step height, turns only while rolling, stops at deep water |
| `WATER` | Floats at the level it was built at, runs aground on land; hull interior is kept dry when docked |
| `SUBMARINE` | Free movement under water, cannot leave it |
| `HOVER` | Free vertical movement; hangs still with no input |
| `PLANE` | Rolls on the ground, needs take-off speed, pitches, stalls when too slow |
| `RAIL` | Follows real rails, curves and slopes, on two bogies so long bodies take curves properly |

Shipped types: `car`, `truck`, `boat`, `ship`, `submarine`, `airship`, `helicopter`, `plane`, `train`.
Types are YAML files, so owners can add more without code.

### Collisions (M1)
- Crafts stop at blocks, at parked crafts and at each other. Nothing is damaged or pushed.
- A craft that finds something inside it, such as a block placed there, can always move out.
- The world border and the build limits hold crafts too.

**Players and mobs in the way** are shoved along and to the nearer side, by any part of the craft that moves,
such as the end of a turning ship.
- Above `bystanders.hurt-above` (8 blocks per second) it hurts, at most once a second. A car at full speed costs
  three hearts, a plane seven, before armour.
- It counts as an attack by whoever drives or last drove, so PvP settings and protection plugins decide whether it
  hurts. With no driver online, players are only shoved.
- People aboard are never touched, nor is anyone for two seconds after getting off.
- A craft that docks on someone moves them out of its blocks.
- `CraftHitEntityEvent` lets other plugins change the damage or stop it altogether.

### Interactive while moving (M1)
- **Seats:** right-click any stair block to sit.
- **Ride-along:** anyone standing on the craft at launch is seated where they stand. Mobs aboard come too.
- **Cargo:** chests, trapped chests and barrels open and work while the craft moves. By default only for the
  owner and trusted players (`cargo.access`), since protection plugins cannot guard a moving chest.
- **Doors, trapdoors, gates** open and close.
- **Lamps:** click one to toggle it; click a lever to toggle every lamp aboard.
- **Horn:** click a bell or note block.
- **Fuel:** burned from cargo automatically, or click the helm holding fuel.

### Ownership and safety (M1)
- The player who first launches a craft owns it. `/movable trust <player>` shares it.
- Crafts never overwrite blocks. They dock only into air, replaceable plants, or liquid.
- Protection plugins are asked before blocks are taken or placed (section 7).
- Crash recovery, so a server crash neither deletes nor duplicates a craft (section 5).
- Limits: blocks per type, visible blocks per craft, block entities per craft, active crafts per player and per server.

### Planned
- **M2:** parked crafts travelling on another one, such as a car on a ferry; coupled train wagons; item frames and paintings aboard
  (M1 refuses to launch and says why); economy hooks; WorldGuard region flags.
- **M3:** hull damage, sinking, cannons.

### Not possible, or deliberately not done
- **Walking around on a moving craft.** Display entities have no collision and a vanilla client cannot
  be given a moving floor cheaply. People ride in seats; ride-along makes this automatic.
- **Dry open hulls while moving.** The client draws sea water inside an open boat under way.
  It is dry again once docked.
- **Banking (roll).** An entity has yaw and pitch only. Rolling would resend every block's transform.
- **Working machines aboard.** Furnaces, hoppers and redstone pause while a craft is active.

## 3. Types

Each file in `types/` defines one type. Speeds are blocks per second.

| Key | Meaning |
|---|---|
| `drive` | One of the drives above |
| `min-blocks`, `max-blocks` | Size limits |
| `max-speed`, `reverse-speed`, `acceleration`, `braking`, `drag` | Longitudinal motion |
| `turn-rate` | Degrees per second at full steer |
| `throttle` | `HOLD` or `LEVER` |
| `vertical-speed` | Rise and sink rate (`HOVER`, `SUBMARINE`) |
| `climb` | Highest step in blocks (`LAND`, `PLANE` on the ground) |
| `takeoff-speed`, `max-pitch` | `PLANE` |
| `fuel.per-second` | Burn at full throttle, in furnace seconds. `0` means no fuel needed |
| `required-blocks` | Minimum share of the craft, e.g. `"#minecraft:wool": 20` percent |
| `forbidden-blocks` | Never allowed aboard |

A bad type file is reported by name and skipped. It does not stop the others loading.

## 4. Detection

A flood fill from the helm through faces and edges. It never enters blocks in `detection.not-craft`.

**Ground guard.** For every drive except the two water ones the fill is done from the helm's level
downwards, one level at a time:
- if taking a level pushes the craft past `max-blocks`, that level is ground and the fill stops above it;
- a level whose edge is mostly against solid blocks is ground: that is how a road or runway set into the
  landscape looks. A flat body has open air around it. A paved slab laid on top of the ground does too, so
  a craft standing on a small one picks it up unless there is a gap; `/movable inspect` shows this.

A craft that does not fit even without going below the helm is refused with its size.

**Forward** is the opposite of the way the helm sign faces.

## 5. Never lose or duplicate a craft

While active, a craft's blocks exist only in the plugin, so it is written to disk as it is lifted.
Saves go to a temporary file which is then renamed, on one background thread.

| Moment | On disk |
|---|---|
| Lifted | `ACTIVE`, with all blocks, block entity data and the site it left |
| Cargo closed | Contents updated |
| Docked | `DOCKED` at the new site. Block data is **kept** for `recovery.keep-minutes`, because the world's own chunks may not have been saved yet |
| After that, or once someone changes those blocks | Block data dropped; the block list remains |

On start-up, each craft that still has block data is compared with the world at every recent site.
If its blocks are at any of them (90% match), that copy is the craft. Only if they are at none is the
craft restored, at its newest site if clear, otherwise `STOWED` for `/movable recall`. A craft that is
mostly there, because the server saved half way through lifting or placing, has its missing blocks put back.

A normal shutdown docks every craft first, and stows any that cannot dock.

**Known limit:** items moved between a player and a craft's cargo in the moments before a crash can be
lost or doubled, as with any vanilla chest, because players and chunks are saved at different times.

## 6. Performance contract

- Nothing is `O(blocks)` per tick while driving straight, apart from terrain checks over the skin and
  the server's own bookkeeping for the display entities.
- Launching and docking stay within `performance.budget-ms` per tick (default 2 ms), shared by all crafts.
  Two things take one tick whatever it costs: capturing block entities, so that nothing can be duplicated
  (their number is capped), and measuring the craft's shape, about 1 ms per thousand blocks.
- Update interval grows with visible size: every tick up to 250 visible blocks, every 2 up to 800, then every 3.
- Clients smooth each update over one tick more than the interval.
- When the server falls behind (average tick above `performance.shed-above-mspt`) the interval doubles.

Measured results are in [PERFORMANCE.md](PERFORMANCE.md).

## 7. Working with other plugins

- **Protection:** for each column of the craft, the top and bottom block are tested with a
  `BlockBreakEvent` on behalf of the player (subclass `ProtectionProbeEvent`). Any plugin that cancels
  breaking blocks there also stops launching and docking. Plugins that log or reward breaking should
  ignore the subclass. Turn off with `protection.probe: false`.
- **API events:** `CraftLaunchEvent`, `CraftEnterChunkEvent`, `CraftHitEntityEvent` and `CraftDockEvent`, all
  cancellable.

## 8. Commands and permissions

| Command | Permission | Default |
|---|---|---|
| (launching a craft) | `movable.pilot`, and `movable.type.<type>` | everyone |
| `/movable types`, `list`, `info`, `inspect`, `refit`, `trust`, `untrust`, `recall`, `dock` | `movable.use` | everyone |
| `/movable stats`, `reload` | `movable.admin` | op |
| Use any craft | `movable.bypass.owner` | op |

## 9. Code layout

`core` is plain Java with no server classes (geometry, motion, rails, file format) and is unit tested.
Everything else adapts it to Paper. The plugin uses the public Paper API with one exception, setting an
entity's position directly: `Entity.teleport` on an occupied seat re-teleports the rider every tick and
takes over their camera. That call is isolated in one class, which refuses to start on a server where it
is missing instead of misbehaving.
