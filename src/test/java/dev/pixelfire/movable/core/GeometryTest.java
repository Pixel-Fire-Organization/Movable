package dev.pixelfire.movable.core;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.pixelfire.movable.core.geom.Cells;
import dev.pixelfire.movable.core.geom.Heading;
import dev.pixelfire.movable.core.geom.Hull;
import dev.pixelfire.movable.core.geom.VoxelRay;
import java.util.BitSet;
import java.util.stream.LongStream;
import org.junit.jupiter.api.Test;

class GeometryTest {
    static long[] box(int x0, int y0, int z0, int x1, int y1, int z1) {
        LongStream.Builder cells = LongStream.builder();
        for (int x = x0; x <= x1; x++) {
            for (int y = y0; y <= y1; y++) {
                for (int z = z0; z <= z1; z++) {
                    cells.add(Cells.pack(x, y, z));
                }
            }
        }
        return cells.build().toArray();
    }

    @Test
    void cellsKeepNegativeCoordinates() {
        for (int[] c : new int[][] {{0, 0, 0}, {-1, -2, -3}, {1000, -64, -99999}, {-1048576, 1048575, 5}}) {
            long cell = Cells.pack(c[0], c[1], c[2]);
            assertArrayEquals(c, new int[] {Cells.x(cell), Cells.y(cell), Cells.z(cell)});
        }
    }

    @Test
    void quarterTurnsAgreeWithYaw() {
        long forward = Cells.pack(0, 0, 1);
        for (int q = 0; q < 4; q++) {
            long turned = Cells.turn(forward, q);
            assertEquals(Heading.forwardX(q * 90f), Cells.x(turned), 1e-9);
            assertEquals(Heading.forwardZ(q * 90f), Cells.z(turned), 1e-9);
        }
        assertEquals(Cells.pack(3, 1, -7), Cells.turn(Cells.turn(Cells.pack(3, 1, -7), 1), 3));
    }

    @Test
    void headingRoundTrips() {
        for (float yaw = -179; yaw < 180; yaw += 7) {
            assertEquals(yaw, Heading.of(Heading.forwardX(yaw), Heading.forwardZ(yaw)), 1e-3);
        }
        assertEquals(3, Heading.quarters(-90));
        assertEquals(2, Heading.quarters(-179));
        assertEquals(0, Heading.quarters(44));
    }

    @Test
    void enclosedCellsAreHiddenOnlyBehindOpaqueBlocks() {
        Hull hull = new Hull(box(0, 0, 0, 2, 2, 2));
        BitSet opaque = new BitSet();
        opaque.set(0, 27);
        assertEquals(26, hull.visible(opaque).length);
        opaque.clear(hull.indexOf(1, 2, 1));
        assertEquals(27, hull.visible(opaque).length);
        assertEquals(26, hull.skin().length);
    }

    @Test
    void openBoatInteriorIsDryButTheSeaIsNot() {
        // A 5x3x5 tub, open on top, with a two-deep hollow of 3x3.
        long[] tub = LongStream.of(box(0, 0, 0, 4, 2, 4))
            .filter(c -> Cells.y(c) == 0 || Cells.x(c) == 0 || Cells.x(c) == 4 || Cells.z(c) == 0 || Cells.z(c) == 4)
            .toArray();
        assertEquals(9, new Hull(tub).drySpaces(1).length);
        assertEquals(18, new Hull(tub).drySpaces(2).length);
        // A hole in the side lets the sea into that level and the one joined to it.
        long[] holed = LongStream.of(tub).filter(c -> c != Cells.pack(0, 1, 2)).toArray();
        assertEquals(0, new Hull(holed).drySpaces(1).length);
    }

    @Test
    void rayFindsTheFirstCell() {
        Hull hull = new Hull(box(0, 0, 0, 2, 0, 2));
        int hit = VoxelRay.cast(hull, 1.5, 5, 1.5, 0, -1, 0, 6, -1);
        assertEquals(hull.indexOf(1, 0, 1), hit);
        assertEquals(-1, VoxelRay.cast(hull, 1.5, 5, 1.5, 0, -1, 0, 3, -1));
        assertEquals(-1, VoxelRay.cast(hull, 1.5, 5, 1.5, 0, 1, 0, 50, -1));
        assertEquals(hull.indexOf(1, 0, 0), VoxelRay.cast(hull, 0.5, 0.9, 0.5, 1, -0.1, 0, 6, hull.indexOf(0, 0, 0)));
        assertTrue(VoxelRay.cast(hull, -3, 0.5, 0.5, 1, 0, 0.1, 6, -1) >= 0);
    }
}
