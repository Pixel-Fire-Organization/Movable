# What the tests play through

Every scenario runs on a real Paper server. How to run them is in [TESTING.md](TESTING.md). To run only some:
`ONLY="head-on" tools/test.sh integration`.

## Integration: vehicles without players

**One vehicle at a time**

| Scenario | Checks |
|---|---|
| land | A car on a road leaves the road behind, climbs a kerb, burns its coal, carries a cow, turns, docks turned. Double chest, jukebox, furnace and sign keep their contents. Two launches of the same blocks make one car |
| water | The sea closes behind a boat, it sails level, and is dry inside when docked |
| under water | A submarine dives, moves, surfaces no higher than it was built, and is dry inside |
| rails | A train takes a curve, stops at the end of the track, leaves the rails alone |
| refusals and helicopter | Missing wool, water or rails; another plugin saying no; no fuel; killed displays are drawn again; docking in the air |
| no room to dock | Boxed in, it is stowed instead of lost, and can be recalled |
| plane | Keeps wings and wheels, needs speed to take off, lands and stops |

**Traffic**

| Scenario | Checks |
|---|---|
| eight cars at once | Launch, drive and dock in the same moment without losing or doubling a block |
| head-on | Two cars stop at each other's bumpers, can back away, and dock |
| into the back of a stopped car | It stops, and does not push the other |
| into a parked car | It stops, does not climb over, and the parked car is unharmed |
| passing with a block to spare | No collision where there is none |
| two trains on one track | The second stops behind the first and follows when it leaves |
| landing a helicopter on a ship | It rests on the deck and takes off again |
| two unknown crafts that touch | They count as one until each has been launched on its own |
| two parked cars touching | Only the one that is launched leaves |

**Edge cases**

| Scenario | Checks |
|---|---|
| into a wall at full speed, at an angle | Stops, wall whole, can back out |
| off a cliff | Lands on its wheels and drives on |
| up to a deep pond | Stops at the edge and can turn back |
| over slabs, carpet and grass | Climbs and descends, flattens nothing |
| a house on wheels, turned every way | Door, bed, torch, ladder, button, lever, banner, flower pot, carpet, pressure plate, lantern, shulker box, lectern, hopper, anvil, stairs, log: all in place after each of four quarter turns, with their contents |
| launched and docked fifteen times | Same craft, same blocks, same chest |
| blocks broken while parked | Launches with what is left and does not take what replaced it |
| blown up while parked | A later crash does not bring the lost blocks back |
| a block placed inside a moving craft | It is not stuck and does not eat the block |
| parked askew against a wall | Finds a place without touching the wall |
| to the top of the world, to the world border | Stops there and can dock |
| /movable reload under way | Keeps driving |
| world unloaded under way | Docks first, and is there when the world is loaded again |

**Mobs in the way**

| Scenario | Checks |
|---|---|
| a cow in front of a car setting off | Shoved aside, not hurt |
| a cow in front of a fast car | Hurt once and thrown aside, the car is not slowed |
| a cow in front of a plane at full speed | Not missed between two ticks, does not survive |
| a cow under a landing helicopter | Moved out from under it unhurt |
| a cow beside a craft turning on the spot | The end that swings hits it, the middle does not |
| a cow where a craft docks | Moved out of the blocks, not buried |
| another plugin protects the cow | Neither hurt nor moved |

**Chunks**

Flying into chunks that are not loaded, flying and driving into chunks that do not exist yet, each on a quiet
server and on one where every tick is overloaded and 400 other chunks are being made. Checks that the craft gets
there by itself with its throttle where it was, never makes the server load a chunk on the spot, never jumps,
never is where the world is not, and never falls through missing ground. A train is not fooled into seeing the end
of the track where rails are not loaded.

**After a crash**

The server is halted with one craft gone from the saved world, one still in it, and one only partly saved. After a
restart each exists once, whole, with its chest.

## End-to-end: real clients

| Scenario | Checks |
|---|---|
| one player from sign to quitting | Writes the sign, launches from the helm, drives, brakes, opens the chest and a gate on the move, is warned before jumping off, leaves, launches again, quits. The camera is never taken over; traffic stays under its limits |
| a passenger who is not trusted | Comes along when standing on the car; cannot open the barrel or take the wheel until trusted; then can drive |
| jumping off at speed | One sneak warns, two get off, the car goes on and does not run them over |
| standing in the road | Thrown aside, loses three hearts; with little health it kills, and says who was driving |
| standing in the road where players cannot be hurt | With PvP off they are moved but not hurt |
| dying at the controls | The car stops and docks, the driver respawns |
| teleporting away from the controls | Works at once, and the car docks |
| launching a second car | Refused by the limit until the first has docked |
| taking a car apart and adding to it | Broken blocks are missed, new ones join after a refit, breaking the helm ends it |
| launching while someone has the chest open | It closes for them, nothing is lost or doubled |
| stopping on protected land | Stowed, cannot be recalled there, comes back whole once allowed |
| exploring by helicopter | Real speed into land that does not exist yet, on a quiet and on an overloaded server |
| the driver leaves the server with a passenger aboard | The car docks and the passenger stands on it, not in it |

## Performance

Launch time, plugin time and server time for crafts of 64, 526 and 4,921 blocks, against limits.

## Known gaps

This does not work yet, so there is no test for it:

- A vehicle parked on another one, such as a car on a ferry, does not travel with it. It is left where it stood.
