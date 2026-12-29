# Testing

`./gradlew test` runs the unit tests for geometry, detection, driving, rails and the file format.

`tools/selftest.sh <paper.jar> <mode>` runs a real server in `run/<mode>` with a second plugin that builds
crafts, drives them and checks the result. It deletes `run/<mode>` first. Start Paper
once where its jar is, so that each run does not download Minecraft again. The script starts the server
with Mojang's EULA accepted, so only use it if you accept the [EULA](https://aka.ms/MinecraftEULA).

| Mode | Covers |
|---|---|
| `land` | Launch, racing launches, driving, steps, turning, docking turned, chests and other block data, relaunch |
| `water` | Boats, dry interiors, trains |
| `air` | Refusals, fuel, flight, killed displays, no room to dock, stowing, recall |
| `crash`, then `recover` | Halts the server with crafts in three states of being saved, restarts, checks none is lost or doubled |
| `player` | A real network client: helm, seat, keys, chests, sneaking, leaving the server, protection, bandwidth |
| `bench` | The numbers in [PERFORMANCE.md](PERFORMANCE.md). Run it alone |

`player` needs Node (`npm install` in `tools/testbot`), and `ViaVersion.jar` and `ViaBackwards.jar` in
`tools/testbot/plugins`, because the client library lags behind current Minecraft versions.

## Not covered by any of this

How it looks. The tests check what the server does and what is sent to a client, not what is drawn on
screen. Check smoothness and appearance by playing after changing `CraftView`.
