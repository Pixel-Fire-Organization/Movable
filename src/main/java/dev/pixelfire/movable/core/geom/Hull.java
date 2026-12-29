package dev.pixelfire.movable.core.geom;

import it.unimi.dsi.fastutil.ints.IntArrayList;
import it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongArrayFIFOQueue;
import it.unimi.dsi.fastutil.longs.LongArrayList;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import java.util.BitSet;

/** The shape of a craft: bounds, which cells can be seen or hit, and which spaces inside it stay dry. */
public final class Hull {
    private static final int[][] FACES = {{1, 0, 0}, {-1, 0, 0}, {0, 1, 0}, {0, -1, 0}, {0, 0, 1}, {0, 0, -1}};

    private final long[] cells;
    private final Long2IntOpenHashMap index;
    public final int minX;
    public final int minY;
    public final int minZ;
    public final int maxX;
    public final int maxY;
    public final int maxZ;

    public Hull(long[] cells) {
        if (cells.length == 0) {
            throw new IllegalArgumentException("a hull needs at least one cell");
        }
        this.cells = cells;
        this.index = new Long2IntOpenHashMap(cells.length);
        this.index.defaultReturnValue(-1);
        int x0 = Integer.MAX_VALUE;
        int y0 = Integer.MAX_VALUE;
        int z0 = Integer.MAX_VALUE;
        int x1 = Integer.MIN_VALUE;
        int y1 = Integer.MIN_VALUE;
        int z1 = Integer.MIN_VALUE;
        for (int i = 0; i < cells.length; i++) {
            long cell = cells[i];
            index.put(cell, i);
            x0 = Math.min(x0, Cells.x(cell));
            y0 = Math.min(y0, Cells.y(cell));
            z0 = Math.min(z0, Cells.z(cell));
            x1 = Math.max(x1, Cells.x(cell));
            y1 = Math.max(y1, Cells.y(cell));
            z1 = Math.max(z1, Cells.z(cell));
        }
        this.minX = x0;
        this.minY = y0;
        this.minZ = z0;
        this.maxX = x1;
        this.maxY = y1;
        this.maxZ = z1;
    }

    public int size() {
        return cells.length;
    }

    public long cell(int i) {
        return cells[i];
    }

    /** Index of the cell at these coordinates, or -1. */
    public int indexOf(int x, int y, int z) {
        return index.get(Cells.pack(x, y, z));
    }

    public int height() {
        return maxY - minY + 1;
    }

    /** Cells with a side that is not covered by an opaque cube. Only these need drawing. */
    public int[] visible(BitSet opaque) {
        IntArrayList out = new IntArrayList();
        for (int i = 0; i < cells.length; i++) {
            for (int[] face : FACES) {
                int neighbour = index.get(Cells.offset(cells[i], face[0], face[1], face[2]));
                if (neighbour < 0 || !opaque.get(neighbour)) {
                    out.add(i);
                    break;
                }
            }
        }
        return out.toIntArray();
    }

    /** Cells with a side open to the outside or to an inner space. Only these can touch terrain. */
    public int[] skin() {
        IntArrayList out = new IntArrayList();
        for (int i = 0; i < cells.length; i++) {
            for (int[] face : FACES) {
                if (!index.containsKey(Cells.offset(cells[i], face[0], face[1], face[2]))) {
                    out.add(i);
                    break;
                }
            }
        }
        return out.toIntArray();
    }

    /**
     * Empty spaces at or below a level that water outside could not flow into, such as the inside of an
     * open boat. Water is only considered to spread at or below that level, so an open top does not count.
     */
    public long[] drySpaces(int waterLevel) {
        int top = Math.min(waterLevel, maxY);
        LongArrayList dry = new LongArrayList();
        if (top < minY) {
            return dry.toLongArray();
        }
        LongOpenHashSet wet = new LongOpenHashSet();
        LongArrayFIFOQueue queue = new LongArrayFIFOQueue();
        long start = Cells.pack(minX - 1, minY - 1, minZ - 1);
        wet.add(start);
        queue.enqueue(start);
        while (!queue.isEmpty()) {
            long cell = queue.dequeueLong();
            for (int[] face : FACES) {
                int x = Cells.x(cell) + face[0];
                int y = Cells.y(cell) + face[1];
                int z = Cells.z(cell) + face[2];
                if (x < minX - 1 || x > maxX + 1 || y < minY - 1 || y > top || z < minZ - 1 || z > maxZ + 1) {
                    continue;
                }
                long next = Cells.pack(x, y, z);
                if (!index.containsKey(next) && wet.add(next)) {
                    queue.enqueue(next);
                }
            }
        }
        for (int y = minY; y <= top; y++) {
            for (int x = minX; x <= maxX; x++) {
                for (int z = minZ; z <= maxZ; z++) {
                    long cell = Cells.pack(x, y, z);
                    if (!index.containsKey(cell) && !wet.contains(cell)) {
                        dry.add(cell);
                    }
                }
            }
        }
        return dry.toLongArray();
    }
}
