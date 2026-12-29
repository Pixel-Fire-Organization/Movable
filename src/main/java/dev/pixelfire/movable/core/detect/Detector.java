package dev.pixelfire.movable.core.detect;

import dev.pixelfire.movable.core.geom.Cells;
import it.unimi.dsi.fastutil.longs.LongArrayList;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;

/**
 * Finds the blocks of a craft by spreading out from its helm.
 *
 * <p>With the ground guard on, the search never goes below the current floor. Once nothing is left at or
 * above it the floor drops one level. A level that turns out to be ground is taken back out: one that makes
 * the craft too big, or one set into solid surroundings the way a road is. A flat car body looks the same
 * as a road from above, but has open air around it.
 * The search runs in slices so a large craft does not hold up a tick.
 */
public final class Detector {
    /** Tells the detector what is in the world. */
    public interface Source {
        /** Whether this block could be part of a craft. */
        boolean isCraft(int x, int y, int z);

        /** Whether something solid is here, craft or not. */
        boolean isSolid(int x, int y, int z);
    }

    public enum Result { RUNNING, FOUND, TOO_BIG }

    private static final int[][] SIDES = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}};
    private static final int CLOCK_CHECK_INTERVAL = 32;
    private static final int[][] NEIGHBOURS = neighbours();

    private final Source source;
    private final int maxBlocks;
    private final boolean guardGround;
    private final LongArrayList found = new LongArrayList();
    private final LongOpenHashSet seen = new LongOpenHashSet();
    private LongArrayList below = new LongArrayList();
    private int cursor;
    private int floor;
    private int levelStart = -1;
    private Result result = Result.RUNNING;

    public Detector(Source source, int x, int y, int z, int maxBlocks, boolean guardGround) {
        this.source = source;
        this.maxBlocks = maxBlocks;
        this.guardGround = guardGround;
        this.floor = guardGround ? y : Integer.MIN_VALUE;
        long start = Cells.pack(x, y, z);
        seen.add(start);
        found.add(start);
    }

    /** Works until done or until {@link System#nanoTime()} passes the deadline. */
    public Result run(long deadline) {
        int untilClock = CLOCK_CHECK_INTERVAL;
        while (result == Result.RUNNING) {
            if (cursor < found.size()) {
                spread(found.getLong(cursor++));
                if (found.size() > maxBlocks) {
                    finishLevel(true);
                }
            } else {
                finishLevel(levelStart >= 0 && isSunkIn());
            }
            if (--untilClock == 0) {
                untilClock = CLOCK_CHECK_INTERVAL;
                if (System.nanoTime() - deadline >= 0) {
                    break;
                }
            }
        }
        return result;
    }

    public long[] cells() {
        return found.toLongArray();
    }

    private void spread(long cell) {
        int cx = Cells.x(cell);
        int cy = Cells.y(cell);
        int cz = Cells.z(cell);
        for (int[] d : NEIGHBOURS) {
            int x = cx + d[0];
            int y = cy + d[1];
            int z = cz + d[2];
            long next = Cells.pack(x, y, z);
            if (!seen.add(next) || !source.isCraft(x, y, z)) {
                continue;
            }
            if (y < floor) {
                below.add(next);
            } else {
                found.add(next);
            }
        }
    }

    /** Whether at least half of the open edge of the newest level is against something solid. */
    private boolean isSunkIn() {
        LongOpenHashSet level = new LongOpenHashSet();
        for (int i = levelStart; i < found.size(); i++) {
            if (Cells.y(found.getLong(i)) == floor) {
                level.add(found.getLong(i));
            }
        }
        int solid = 0;
        int open = 0;
        for (long cell : level) {
            for (int[] side : SIDES) {
                int x = Cells.x(cell) + side[0];
                int z = Cells.z(cell) + side[1];
                if (level.contains(Cells.pack(x, floor, z))) {
                    continue;
                }
                if (source.isSolid(x, floor, z)) {
                    solid++;
                } else {
                    open++;
                }
            }
        }
        return solid > 0 && solid >= open;
    }

    private void finishLevel(boolean isGround) {
        if (isGround) {
            if (levelStart < 0) {
                result = Result.TOO_BIG;
                return;
            }
            found.size(levelStart);
            result = Result.FOUND;
            return;
        }
        if (!guardGround || below.isEmpty()) {
            result = Result.FOUND;
            return;
        }
        levelStart = found.size();
        floor--;
        LongArrayList waiting = below;
        below = new LongArrayList();
        for (int i = 0; i < waiting.size(); i++) {
            long cell = waiting.getLong(i);
            if (Cells.y(cell) < floor) {
                below.add(cell);
            } else {
                found.add(cell);
            }
        }
    }

    /** Faces and edges, not corners. */
    private static int[][] neighbours() {
        int[][] out = new int[18][];
        int n = 0;
        for (int x = -1; x <= 1; x++) {
            for (int y = -1; y <= 1; y++) {
                for (int z = -1; z <= 1; z++) {
                    int distance = Math.abs(x) + Math.abs(y) + Math.abs(z);
                    if (distance == 1 || distance == 2) {
                        out[n++] = new int[] {x, y, z};
                    }
                }
            }
        }
        return out;
    }
}
