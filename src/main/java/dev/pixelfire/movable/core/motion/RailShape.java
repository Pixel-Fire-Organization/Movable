package dev.pixelfire.movable.core.motion;

/** A rail block's two ends. Each end is a side of the block and whether it is at the block's top. */
public enum RailShape {
    NORTH_SOUTH(Side.NORTH, false, Side.SOUTH, false),
    EAST_WEST(Side.EAST, false, Side.WEST, false),
    ASCENDING_EAST(Side.EAST, true, Side.WEST, false),
    ASCENDING_WEST(Side.WEST, true, Side.EAST, false),
    ASCENDING_NORTH(Side.NORTH, true, Side.SOUTH, false),
    ASCENDING_SOUTH(Side.SOUTH, true, Side.NORTH, false),
    SOUTH_EAST(Side.SOUTH, false, Side.EAST, false),
    SOUTH_WEST(Side.SOUTH, false, Side.WEST, false),
    NORTH_WEST(Side.NORTH, false, Side.WEST, false),
    NORTH_EAST(Side.NORTH, false, Side.EAST, false);

    enum Side {
        NORTH(0, -1), SOUTH(0, 1), EAST(1, 0), WEST(-1, 0);

        final int dx;
        final int dz;

        Side(int dx, int dz) {
            this.dx = dx;
            this.dz = dz;
        }

        Side opposite() {
            return switch (this) {
                case NORTH -> SOUTH;
                case SOUTH -> NORTH;
                case EAST -> WEST;
                case WEST -> EAST;
            };
        }
    }

    record End(Side side, boolean high) {
    }

    final End first;
    final End second;

    RailShape(Side first, boolean firstHigh, Side second, boolean secondHigh) {
        this.first = new End(first, firstHigh);
        this.second = new End(second, secondHigh);
    }

    /** Distance a train covers on this rail. */
    double length() {
        double dx = (first.side.dx - second.side.dx) * 0.5;
        double dy = first.high == second.high ? 0 : 1;
        double dz = (first.side.dz - second.side.dz) * 0.5;
        return Math.sqrt(dx * dx + dy * dy + dz * dz);
    }

    End other(End end) {
        return end == first ? second : first;
    }

    /** The end on this side at this height, or null. */
    End end(Side side, boolean high) {
        if (first.side == side && first.high == high) {
            return first;
        }
        return second.side == side && second.high == high ? second : null;
    }
}
