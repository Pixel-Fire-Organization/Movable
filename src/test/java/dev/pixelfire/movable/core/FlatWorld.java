package dev.pixelfire.movable.core;

import dev.pixelfire.movable.core.geom.Cells;
import dev.pixelfire.movable.core.motion.RailShape;
import dev.pixelfire.movable.core.motion.Terrain;
import java.util.HashMap;
import java.util.Map;

/** Solid below y=64, open above, with exceptions. */
final class FlatWorld implements Terrain {
    private final Map<Long, Kind> blocks = new HashMap<>();
    private final Map<Long, RailShape> rails = new HashMap<>();

    void set(int x, int y, int z, Kind kind) {
        blocks.put(Cells.pack(x, y, z), kind);
    }

    void fill(int x0, int y0, int z0, int x1, int y1, int z1, Kind kind) {
        for (int x = x0; x <= x1; x++) {
            for (int y = y0; y <= y1; y++) {
                for (int z = z0; z <= z1; z++) {
                    set(x, y, z, kind);
                }
            }
        }
    }

    void rail(int x, int y, int z, RailShape shape) {
        rails.put(Cells.pack(x, y, z), shape);
    }

    /** Another craft: everything from this z on. */
    double craftFrom = Double.POSITIVE_INFINITY;

    @Override
    public boolean craftsNear() {
        return craftFrom != Double.POSITIVE_INFINITY;
    }

    @Override
    public boolean craftAt(double x, double y, double z) {
        return z >= craftFrom;
    }

    @Override
    public Kind kind(int x, int y, int z) {
        return blocks.getOrDefault(Cells.pack(x, y, z), y < 64 ? Kind.SOLID : Kind.OPEN);
    }

    @Override
    public double top(int x, int y, int z) {
        return 1;
    }

    @Override
    public RailShape rail(int x, int y, int z) {
        return rails.get(Cells.pack(x, y, z));
    }
}
