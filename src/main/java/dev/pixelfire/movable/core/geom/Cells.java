package dev.pixelfire.movable.core.geom;

/** Block coordinates packed into a long: 21 signed bits per axis. */
public final class Cells {
    private static final int BITS = 21;
    private static final long MASK = (1L << BITS) - 1;

    private Cells() {
    }

    public static long pack(int x, int y, int z) {
        return (x & MASK) << (2 * BITS) | (y & MASK) << BITS | (z & MASK);
    }

    public static int x(long cell) {
        return (int) (cell << 1 >> (64 - BITS));
    }

    public static int y(long cell) {
        return (int) (cell << (64 - 2 * BITS) >> (64 - BITS));
    }

    public static int z(long cell) {
        return (int) (cell << (64 - BITS) >> (64 - BITS));
    }

    public static long offset(long cell, int dx, int dy, int dz) {
        return pack(x(cell) + dx, y(cell) + dy, z(cell) + dz);
    }

    /** Turns a cell about the origin by quarter turns, in the direction of increasing yaw. */
    public static long turn(long cell, int quarters) {
        int x = x(cell);
        int z = z(cell);
        return switch (Math.floorMod(quarters, 4)) {
            case 1 -> pack(-z, y(cell), x);
            case 2 -> pack(-x, y(cell), -z);
            case 3 -> pack(z, y(cell), -x);
            default -> cell;
        };
    }
}
