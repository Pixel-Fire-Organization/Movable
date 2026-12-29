package dev.pixelfire.movable.core;

import static org.junit.jupiter.api.Assertions.assertEquals;

import dev.pixelfire.movable.core.detect.Detector;
import dev.pixelfire.movable.core.geom.Cells;
import java.util.HashSet;
import java.util.Set;
import org.junit.jupiter.api.Test;

class DetectorTest {
    private static final long FOREVER = Long.MAX_VALUE / 2;
    private final Set<Long> blocks = new HashSet<>();

    private void fill(int x0, int y0, int z0, int x1, int y1, int z1) {
        for (long cell : GeometryTest.box(x0, y0, z0, x1, y1, z1)) {
            blocks.add(cell);
        }
    }

    /** Everything below y=64 that is not a craft block is earth. */
    private Detector detect(int x, int y, int z, int max, boolean guard) {
        return new Detector(new Detector.Source() {
            @Override
            public boolean isCraft(int a, int b, int c) {
                return blocks.contains(Cells.pack(a, b, c));
            }

            @Override
            public boolean isSolid(int a, int b, int c) {
                return b < 64 || isCraft(a, b, c);
            }
        }, x, y, z, max, guard);
    }

    /** A 3x5 car two high on four wheels, helm at y=66. */
    private int car() {
        fill(0, 65, 0, 2, 66, 4);
        fill(0, 64, 0, 0, 64, 0);
        fill(2, 64, 0, 2, 64, 0);
        fill(0, 64, 4, 0, 64, 4);
        fill(2, 64, 4, 2, 64, 4);
        return 34;
    }

    private static long deadline() {
        return System.nanoTime() + FOREVER;
    }

    @Test
    void aCarDoesNotPickUpAnEndlessRoad() {
        int car = car();
        fill(-50, 63, -50, 50, 63, 50);
        Detector detector = detect(1, 66, 2, 500, true);
        assertEquals(Detector.Result.FOUND, detector.run(deadline()));
        assertEquals(car, detector.cells().length);
    }

    @Test
    void aCarDoesNotPickUpASmallDriveway() {
        int car = car();
        fill(-6, 63, -6, 8, 63, 10);
        Detector detector = detect(1, 66, 2, 5000, true);
        assertEquals(Detector.Result.FOUND, detector.run(deadline()));
        assertEquals(car, detector.cells().length);
    }

    @Test
    void aPlaneKeepsItsLowWings() {
        fill(0, 65, 0, 0, 66, 10);
        fill(-10, 64, 4, 10, 64, 5);
        Detector detector = detect(0, 66, 0, 500, true);
        assertEquals(Detector.Result.FOUND, detector.run(deadline()));
        assertEquals(22 + 42, detector.cells().length);
    }

    @Test
    void aSmallCabKeepsTheLongBodyUnderIt() {
        fill(0, 64, 0, 4, 64, 20);
        fill(2, 65, 2, 2, 65, 3);
        Detector detector = detect(2, 65, 2, 500, true);
        assertEquals(Detector.Result.FOUND, detector.run(deadline()));
        assertEquals(107, detector.cells().length);
    }

    @Test
    void anythingJoinedAtHelmLevelCanMakeItTooBig() {
        car();
        fill(3, 66, 0, 60, 66, 60);
        assertEquals(Detector.Result.TOO_BIG, detect(1, 66, 2, 500, true).run(deadline()));
    }

    @Test
    void stopsAtTheDeadlineAndCarriesOn() {
        fill(0, 64, 0, 19, 69, 19);
        Detector detector = detect(0, 64, 0, 5000, false);
        int slices = 1;
        while (detector.run(System.nanoTime() - 1) == Detector.Result.RUNNING) {
            slices++;
        }
        assertEquals(2400, detector.cells().length);
        assertEquals(true, slices > 10);
    }
}
