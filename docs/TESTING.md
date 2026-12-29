# Testing

`./gradlew test` runs the unit tests for geometry, detection, driving, rails and the file format.

## End-to-end tests

`tools/e2e.sh` builds the plugin, downloads Paper, and plays through the tests below on real servers, side
by side, in about two minutes. A second plugin builds crafts, drives them and checks the result.

```
tools/e2e.sh                     everything, on Paper 26.3
tools/e2e.sh 26.4.1 land player  some of it, on another version
```

It needs Java 25 (as `java`, or in `JAVA`), Node, `jq`, `curl`, and 1.5 GB of memory per test. The servers
are throwaway folders in `run/`, deleted at the start of each run, and are reachable only from the same
machine. They start with Mojang's EULA accepted, on GitHub too, so only use this if you accept the
[EULA](https://aka.ms/MinecraftEULA).

| Test | Covers |
|---|---|
| `land` | Launch, racing launches, driving, steps, turning, docking turned, chests and other block data, relaunch |
| `water` | Boats, submarines, dry interiors, trains |
| `air` | Refusals, fuel, helicopters, planes, killed displays, no room to dock, stowing, recall |
| `crash` | Halts the server with crafts in three states of being saved, restarts it, checks none is lost or doubled |
| `player` | A real network client: writing the sign, helm, seat, keys, chests, sneaking, quitting, protection, traffic |

`tools/selftest.sh <paper.jar> bench` measures the numbers in [PERFORMANCE.md](PERFORMANCE.md). Run it alone.
Logs are in `run/<test>/`.

The client library lags behind Minecraft, so the `player` server also runs ViaVersion and ViaBackwards.

## On GitHub

Every push to `main` or `dev`, and every pull request, runs the unit tests and then each end-to-end test in
its own job, on the stable Paper version and on the newest one. A failure on the newest one is shown but
does not stop a release while that version is a beta. Logs of failed tests are attached to the run.

## Not covered by any of this

How it looks. The tests check what the server does and what is sent to a client, not what is drawn on
screen. Check smoothness and appearance by playing after changing `CraftView`.
