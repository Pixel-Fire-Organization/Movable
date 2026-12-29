# Testing

| Suite | Command | Takes | Covers |
|---|---|---|---|
| Unit | `./gradlew test` | seconds | Geometry, detection, driving, rails and the file format, without a server |
| Integration | `tools/test.sh integration` | 2 minutes | Crafts on a real server: every kind of vehicle, several at once, collisions, edge cases, unloaded chunks, and recovery after the server is halted |
| End-to-end | `tools/test.sh e2e` | 3 minutes | Real network clients, alone and together: signs, seats, keys, chests, trust, dying, teleporting, quitting, exploring |
| Performance | `tools/test.sh performance` | 1.5 minutes | Server time and launch time by craft size. Run it with nothing else going on |

Every scenario is listed in [SCENARIOS.md](SCENARIOS.md).

Add a Paper version to use another one: `tools/test.sh e2e 26.4.1`. The default is 26.3.

`tools/test.sh` downloads Paper, builds the plugin, and runs throwaway servers in `run/<suite>-<version>`,
where the logs are too. It needs Java 25 (as `java`, or in `JAVA`), `jq`, `curl`, about 3 GB of memory, and Node for
`e2e`. The servers are reachable only from the same machine, on port 25600 unless `PORT` says otherwise. They
start with Mojang's EULA accepted, on GitHub too, so only use this if you accept the
[EULA](https://aka.ms/MinecraftEULA).

To test a jar you already have instead of building one, name it in `MOVABLE_JAR`. It has to be the same version
as the source around it.

A suite fails on any failed check, on any error the plugin logs, and if it does not reach its end.

The client library lags behind Minecraft, so the `e2e` server also runs ViaVersion and ViaBackwards.

## On GitHub

- **Every push** to `main` or `dev`, and every pull request, builds the plugin and runs the unit tests.
  Releases wait for that only.
- **Every night** the other three suites run on the latest release of `main` and the latest pre-release of
  `dev`, on Paper 26.3 and 26.4.1. They test the published jar itself; only the test plugin is built, from
  the source of that release.
- **At any time:** Actions, Nightly tests, Run workflow. On `main` and `dev` it does the same as at night. Any
  other branch has no releases, so the plugin is built from it.

GitHub reads the schedule from `main`, so changes to `nightly.yml` take effect once they are merged there.

When a nightly run fails, the reason is on its summary page, the logs are attached, and an issue called
"Nightly tests are failing" is opened or added to. The next night that passes closes it.

## Not covered by any of this

How it looks. The tests check what the server does and what is sent to a client, not what is drawn on
screen. Check smoothness and appearance by playing after changing `CraftView`.
