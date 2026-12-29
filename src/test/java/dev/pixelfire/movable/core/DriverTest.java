package dev.pixelfire.movable.core;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.pixelfire.movable.core.geom.Cells;
import dev.pixelfire.movable.core.geom.Hull;
import dev.pixelfire.movable.core.motion.Body;
import dev.pixelfire.movable.core.motion.Controls;
import dev.pixelfire.movable.core.motion.Drive;
import dev.pixelfire.movable.core.motion.Driver;
import dev.pixelfire.movable.core.motion.Motion;
import dev.pixelfire.movable.core.motion.Motion.Obstacle;
import dev.pixelfire.movable.core.motion.Performance;
import dev.pixelfire.movable.core.motion.Performance.Throttle;
import dev.pixelfire.movable.core.motion.RailShape;
import dev.pixelfire.movable.core.motion.RailTrack;
import dev.pixelfire.movable.core.motion.Terrain.Kind;
import org.junit.jupiter.api.Test;

class DriverTest {
    private static final Controls GO = new Controls(true, false, false, false, false, false);
    private static final Controls GO_RIGHT = new Controls(true, false, false, true, false, false);
    private static final Controls BRAKE = new Controls(false, false, false, false, true, false);
    private static final Controls UP = new Controls(false, false, false, false, true, false);
    private static final Controls DOWN = new Controls(false, false, false, false, false, true);
    private static final Controls GO_UP = new Controls(true, false, false, false, true, false);

    private final FlatWorld world = new FlatWorld();
    private Body body;

    private static Performance spec(Drive drive, Throttle throttle) {
        return new Performance(drive, throttle, 16, 5, 8, 16, 4, 90, 5, 1, 10, 30);
    }

    /** A box craft 3 wide, 2 high and 5 long facing +Z, its pivot at the origin of its cells. */
    private Driver driver(Performance spec, double draught, RailTrack track) {
        Hull hull = new Hull(GeometryTest.box(-1, 0, -2, 1, 1, 2));
        body = new Body(hull, spec.drive(), 0.5, 0, 0.5, 0, draught);
        return new Driver(spec, body, world, track, 1);
    }

    private static void run(Driver driver, Motion m, Controls c, int ticks) {
        for (int i = 0; i < ticks; i++) {
            driver.tick(m, c, true);
        }
    }

    @Test
    void carReachesTopSpeedAndCoastsToAStop() {
        Driver driver = driver(spec(Drive.LAND, Throttle.HOLD), 0, null);
        Motion m = new Motion(0.5, 64, 0.5, 0);
        run(driver, m, GO, 100);
        assertEquals(16 / 20.0, m.speed, 1e-9);
        assertTrue(m.z > 40);
        assertEquals(0.5, m.x, 1e-6);
        assertEquals(64, m.y);
        run(driver, m, Controls.NONE, 200);
        assertEquals(0, m.speed);
    }

    @Test
    void carTurnsOnlyWhileRolling() {
        Driver driver = driver(spec(Drive.LAND, Throttle.HOLD), 0, null);
        Motion m = new Motion(0.5, 64, 0.5, 0);
        run(driver, m, new Controls(false, false, false, true, false, false), 40);
        assertEquals(0, m.heading);
        run(driver, m, GO_RIGHT, 40);
        assertTrue(m.heading > 45, "heading " + m.heading);
        assertTrue(m.x < 0, "turning right from +Z leads towards -X");
    }

    @Test
    void carClimbsStepsButNotWalls() {
        world.fill(-20, 64, 10, 20, 64, 200, Kind.SOLID);
        world.fill(-20, 65, 30, 20, 66, 200, Kind.SOLID);
        Driver driver = driver(spec(Drive.LAND, Throttle.HOLD), 0, null);
        Motion m = new Motion(0.5, 64, 0.5, 0);
        Obstacle met = Obstacle.NONE;
        for (int i = 0; i < 200 && met == Obstacle.NONE; i++) {
            driver.tick(m, GO, true);
            met = m.obstacle;
        }
        assertEquals(Obstacle.TERRAIN, met);
        assertEquals(65, m.y, 1e-6);
        assertTrue(m.z + 2.5 > 28.5 && m.z + 2.5 < 30.6, "stopped with its nose at " + (m.z + 2.5));
    }

    @Test
    void carNeverClimbsAWallHoweverLongItPushes() {
        world.fill(-20, 64, 10, 20, 65, 200, Kind.SOLID);
        Driver driver = driver(spec(Drive.LAND, Throttle.HOLD), 0, null);
        Motion m = new Motion(0.5, 64, 0.5, 0);
        run(driver, m, GO, 400);
        assertEquals(64, m.y, 1e-6);
        assertTrue(m.z < 8, "got to " + m.z);
    }

    /** Four wheels at the corners, a body on them and a cabin: what players build. */
    private static long[] cart() {
        return java.util.stream.LongStream.concat(
            java.util.stream.LongStream.of(GeometryTest.box(-1, 1, -2, 1, 1, 2)),
            java.util.stream.LongStream.of(Cells.pack(-1, 0, -2), Cells.pack(1, 0, -2), Cells.pack(-1, 0, 2),
                Cells.pack(1, 0, 2), Cells.pack(0, 2, 1))).toArray();
    }

    @Test
    void carDoesNotClimbOntoAnotherCar() {
        for (long cell : cart()) {
            world.set(Cells.x(cell), 64 + Cells.y(cell), 42 + Cells.z(cell), Kind.SOLID);
        }
        Body cart = new Body(new Hull(cart()), Drive.LAND, 0.5, 0, 0.5, 0, 0);
        Driver driver = new Driver(spec(Drive.LAND, Throttle.HOLD), cart, world, null, 0);
        Motion m = new Motion(0.5, 64, 0.5, 0);
        for (int i = 0; i < 300; i++) {
            driver.tick(m, GO, true);
            assertEquals(64, m.y, 1e-6);
        }
        assertTrue(m.z > 36 && m.z < 39, "stopped at " + m.z);
    }

    @Test
    void aWideTruckClimbsAStepThatOnlyOneCornerMeets() {
        world.fill(9, 64, 30, 9, 64, 34, Kind.SOLID);
        Body truck = new Body(new Hull(GeometryTest.box(-9, 0, -9, 9, 1, 9)), Drive.LAND, 0.5, 0, 0.5, 0, 0);
        Driver driver = new Driver(spec(Drive.LAND, Throttle.HOLD), truck, world, null, 0);
        Motion m = new Motion(0.5, 64, 0.5, 0);
        run(driver, m, GO, 200);
        assertTrue(m.z > 60, "got to " + m.z);
    }

    @Test
    void carStopsAtDeepWaterButFordsAPuddle() {
        world.fill(-20, 63, 10, 20, 63, 20, Kind.WATER);
        world.fill(-20, 60, 40, 20, 63, 80, Kind.WATER);
        Driver driver = driver(spec(Drive.LAND, Throttle.HOLD), 0, null);
        Motion m = new Motion(0.5, 64, 0.5, 0);
        run(driver, m, GO, 400);
        assertTrue(m.z > 35 && m.z < 42, "stopped at " + m.z);
        run(driver, m, new Controls(false, true, false, false, false, false), 100);
        assertTrue(m.z < 34);
    }

    @Test
    void craftsStopAtEachOther() {
        world.craftFrom = 30;
        Driver driver = driver(spec(Drive.HOVER, Throttle.LEVER), 0, null);
        Motion m = new Motion(0.5, 70, 0.5, 0);
        run(driver, m, GO, 200);
        assertTrue(m.z > 26 && m.z < 28, "stopped at " + m.z);
    }

    @Test
    void aCraftWithSomethingInsideItCanGetAway() {
        world.set(0, 70, 0, Kind.SOLID);
        Driver driver = driver(spec(Drive.HOVER, Throttle.LEVER), 0, null);
        Motion m = new Motion(0.5, 70, 0.5, 0);
        run(driver, m, GO, 100);
        assertTrue(m.z > 20, "got to " + m.z);
    }

    @Test
    void waitingForTheWorldKeepsSpeedAndLever() {
        world.fill(-20, 60, 20, 20, 90, 60, Kind.UNKNOWN);
        Driver driver = driver(spec(Drive.HOVER, Throttle.LEVER), 0, null);
        Motion m = new Motion(0.5, 70, 0.5, 0);
        run(driver, m, GO, 100);
        assertEquals(Obstacle.LOADING, m.obstacle);
        assertEquals(1, m.lever);
        assertEquals(16 / 20.0, m.speed, 1e-9);
        double z = m.z;
        world.fill(-20, 60, 20, 20, 90, 60, Kind.OPEN);
        run(driver, m, Controls.NONE, 10);
        assertEquals(z + 8, m.z, 0.01);
    }

    @Test
    void trainWaitsForRailsThatAreNotLoaded() {
        for (int z = 0; z < 60; z++) {
            world.rail(0, 64, z, RailShape.NORTH_SOUTH);
        }
        world.set(0, 64, 30, Kind.UNKNOWN);
        RailTrack track = RailTrack.start(world, 0, 64, 4, 0, 1);
        Driver driver = driver(spec(Drive.RAIL, Throttle.LEVER), 0, track);
        Motion m = new Motion(0.5, 65, 4.5, 0);
        run(driver, m, GO, 100);
        assertEquals(Obstacle.LOADING, m.obstacle);
        world.set(0, 64, 30, Kind.OPEN);
        run(driver, m, Controls.NONE, 20);
        assertTrue(m.z > 35, "got to " + m.z);
    }

    @Test
    void carFallsOffLedgesAndLands() {
        world.fill(-20, 58, 6, 20, 63, 200, Kind.OPEN);
        Driver driver = driver(spec(Drive.LAND, Throttle.HOLD), 0, null);
        Motion m = new Motion(0.5, 64, 0.5, 0);
        run(driver, m, GO, 100);
        assertEquals(58, m.y, 1e-6);
        assertFalse(m.airborne);
    }

    @Test
    void fastCraftDoNotJumpThroughThinWalls() {
        world.fill(-20, 64, 60, 20, 80, 60, Kind.SOLID);
        Performance quick = new Performance(Drive.HOVER, Throttle.LEVER, 100, 5, 60, 16, 4, 90, 5, 1, 10, 30);
        Driver driver = driver(quick, 0, null);
        Motion m = new Motion(0.5, 70, 0.5, 0);
        run(driver, m, GO, 300);
        assertTrue(m.z < 60, "got to " + m.z);
    }

    @Test
    void unloadedTerrainHoldsACraftUp() {
        world.fill(-20, 60, 20, 20, 90, 40, Kind.UNKNOWN);
        Driver driver = driver(spec(Drive.HOVER, Throttle.LEVER), 0, null);
        Motion m = new Motion(0.5, 70, 0.5, 0);
        run(driver, m, GO, 100);
        assertTrue(m.z < 20);
    }

    @Test
    void boatFloatsAndRunsAground() {
        world.fill(-30, 60, -30, 30, 63, 30, Kind.WATER);
        Driver driver = driver(spec(Drive.WATER, Throttle.HOLD), 8.0 / 9.0, null);
        Motion m = new Motion(0.5, 63, 0.5, 0);
        run(driver, m, Controls.NONE, 20);
        assertEquals(63, m.y, 1e-6);
        Obstacle met = Obstacle.NONE;
        for (int i = 0; i < 200 && met == Obstacle.NONE; i++) {
            driver.tick(m, GO, true);
            met = m.obstacle;
        }
        assertTrue(met != Obstacle.NONE);
        assertTrue(m.z < 31);
        assertEquals(63, m.y, 0.2);
    }

    @Test
    void submarineStaysUnderWater() {
        world.fill(-30, 40, -30, 30, 63, 30, Kind.WATER);
        Driver driver = driver(spec(Drive.SUBMARINE, Throttle.LEVER), 100, null);
        Motion m = new Motion(0.5, 50, 0.5, 0);
        run(driver, m, UP, 200);
        assertEquals(63 + 8.0 / 9.0 - 2, m.y, 1e-6);
        run(driver, m, DOWN, 200);
        assertTrue(m.y < 41 && m.y > 39.4, "rests on the bottom at " + m.y);
    }

    @Test
    void hoverHangsStillWithoutInput() {
        Driver driver = driver(spec(Drive.HOVER, Throttle.LEVER), 0, null);
        Motion m = new Motion(0.5, 64, 0.5, 0);
        run(driver, m, UP, 60);
        assertTrue(m.y > 75);
        run(driver, m, Controls.NONE, 40);
        double y = m.y;
        run(driver, m, Controls.NONE, 40);
        assertEquals(y, m.y);
        assertTrue(m.still());
    }

    @Test
    void planeNeedsSpeedToTakeOffAndLandsAgain() {
        Driver driver = driver(spec(Drive.PLANE, Throttle.LEVER), 0, null);
        Motion m = new Motion(0.5, 64, 0.5, 0);
        run(driver, m, UP, 40);
        assertFalse(m.airborne);
        run(driver, m, GO, 60);
        run(driver, m, GO_UP, 60);
        assertTrue(m.airborne);
        assertTrue(m.y > 70, "at " + m.y);
        run(driver, m, new Controls(false, true, false, false, false, false), 40);
        run(driver, m, Controls.NONE, 600);
        assertFalse(m.airborne);
        assertEquals(64, m.y, 1e-6);
        assertEquals(0, m.pitch);
        assertEquals(0, m.speed);
    }

    @Test
    void outOfFuelCoasts() {
        Driver driver = driver(spec(Drive.LAND, Throttle.HOLD), 0, null);
        Motion m = new Motion(0.5, 64, 0.5, 0);
        driver.tick(m, GO, false);
        assertEquals(0, m.speed);
    }

    @Test
    void trainFollowsACurveUpASlopeAndStopsAtTheEnd() {
        for (int z = 0; z < 20; z++) {
            world.rail(0, 64, z, RailShape.NORTH_SOUTH);
        }
        world.rail(0, 64, 20, RailShape.NORTH_EAST);
        for (int x = 1; x < 20; x++) {
            world.rail(x, 64, 20, RailShape.EAST_WEST);
        }
        for (int i = 0; i < 4; i++) {
            world.rail(20 + i, 64 + i, 20, RailShape.ASCENDING_EAST);
        }
        for (int x = 24; x < 40; x++) {
            world.rail(x, 68, 20, RailShape.EAST_WEST);
        }
        RailTrack track = RailTrack.start(world, 0, 64, 4, 0, 1);
        assertNotNull(track);
        Driver driver = driver(spec(Drive.RAIL, Throttle.LEVER), 0, track);
        Motion m = new Motion(0.5, 65, 4.5, 0);
        boolean leaned = false;
        for (int i = 0; i < 400; i++) {
            driver.tick(m, i < 60 ? GO : Controls.NONE, true);
            leaned |= m.pitch < -20;
            if (m.obstacle == Obstacle.END_OF_TRACK) {
                break;
            }
        }
        assertEquals(Obstacle.END_OF_TRACK, m.obstacle);
        assertEquals(-90, m.heading, 1e-3);
        assertEquals(69, m.y, 1e-6);
        assertEquals(20.5, m.z, 1e-6);
        assertTrue(m.x > 37 && m.x < 39, "stopped at " + m.x);
        assertTrue(leaned);
    }

    @Test
    void trainRunsBackwardsAndForgetsOldTrack() {
        for (int z = -2000; z < 20; z++) {
            world.rail(0, 64, z, RailShape.NORTH_SOUTH);
        }
        RailTrack track = RailTrack.start(world, 0, 64, 4, 0, 1);
        for (int d = 0; d > -1500; d--) {
            assertNotNull(track.at(world, d));
            track.trim(d - 2, d + 2);
        }
        assertEquals(4.5 - 1499, track.at(world, -1499).z(), 1e-6);
        assertNull(track.at(world, -5000));
        assertNull(RailTrack.start(world, 5, 64, 5, 0, 1));
    }

    @Test
    void leverCatchesAtNeutral() {
        Driver driver = driver(spec(Drive.HOVER, Throttle.LEVER), 0, null);
        Motion m = new Motion(0.5, 70, 0.5, 0);
        Controls back = new Controls(false, true, false, false, false, false);
        run(driver, m, GO, 17);
        run(driver, m, back, 60);
        assertEquals(0, m.lever);
        run(driver, m, Controls.NONE, 1);
        run(driver, m, back, 10);
        assertEquals(-0.25, m.lever, 1e-9);
    }

    @Test
    void handbrakeBeatsThrottle() {
        Driver driver = driver(spec(Drive.LAND, Throttle.HOLD), 0, null);
        Motion m = new Motion(0.5, 64, 0.5, 0);
        run(driver, m, GO, 60);
        run(driver, m, BRAKE, 30);
        assertEquals(0, m.speed);
    }
}
