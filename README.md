# Movable

A Paper plugin that turns what players build into vehicles: cars, trucks, boats, ships, submarines,
airships, helicopters, planes and trains. They move smoothly, turn to any angle, and carry passengers,
mobs and working chests. Players need no mods or resource packs.

**Needs:** Paper 26.3 or 26.4, Java 25.

## Playing

1. Build something, for example a car body on four wool wheels, with a stair block as the driver's seat.
2. Put a sign on it by the driver's seat, facing the driver:
   ```
   [Movable]
   car
   Rusty
   ```
   The second line is the type (`/movable types` lists them), the third an optional name.
3. Put coal in a chest aboard, if the type needs fuel.
4. Right-click the sign. You are at the controls.

| Key | Does |
|---|---|
| W / S | Faster / slower or reverse. Planes, trains, ships and airships have a lever that stays where you leave it |
| A / D | Turn |
| Space | Brake; rise in an aircraft or submarine; nose up in a plane |
| Sprint | Descend; nose down in a plane |
| Sneak | Leave the controls. Twice to jump off while moving |

While it moves you can sit on stairs, open chests, doors and gates, ring bells, and switch lamps with a
lever. Leave the controls and the craft docks itself: it becomes ordinary blocks again.

If you add blocks to a craft, look at its sign and use `/movable refit`.

## Running

Put the jar in `plugins` and start the server. Settings are in `plugins/Movable/config.yml`, wording in
`messages.yml`, and one file per vehicle type in `types`. `/movable reload` applies changes.

Building: `./gradlew build`. The plugin is `build/libs/Movable-<version>.jar`. Do not install
`MovableSelfTest`, which is only for testing.

## Releases

Every push that builds and passes the unit tests is released on GitHub:

| Branch | Release | Version |
|---|---|---|
| `main` | A release | `0.1.0`, `0.1.1`, `0.1.2` ... |
| `dev` | A pre-release | `0.1.1-dev.42`, meaning build 42 on the way to `0.1.1` |

The tests on real servers run every night rather than before each release, so look at
[their last result](https://github.com/Pixel-Fire-Organization/Movable/actions/workflows/nightly.yml) before merging
`dev` into `main`.

The last number goes up by itself; to start `0.2.0` or
`1.0.0`, change `version` in `gradle.properties`.

## Documentation

- [Specification](docs/SPEC.md): features, limits, how it works, commands, permissions and events
- [Performance](docs/PERFORMANCE.md): what it costs, measured
- [Testing](docs/TESTING.md), and [every scenario that is tested](docs/SCENARIOS.md)
