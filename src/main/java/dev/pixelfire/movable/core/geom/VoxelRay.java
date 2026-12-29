package dev.pixelfire.movable.core.geom;

/** Finds the first cell of a hull along a ray, walking cell by cell. */
public final class VoxelRay {
    private VoxelRay() {
    }

    /**
     * Coordinates are in the hull's own cell space.
     *
     * @param ignore index of a cell to look through, or -1
     * @return a cell index, or -1 when nothing is in reach
     */
    public static int cast(Hull hull, double ox, double oy, double oz, double dx, double dy, double dz, double reach,
                           int ignore) {
        double length = Math.sqrt(dx * dx + dy * dy + dz * dz);
        if (length < 1.0e-9) {
            return -1;
        }
        dx /= length;
        dy /= length;
        dz /= length;
        int x = (int) Math.floor(ox);
        int y = (int) Math.floor(oy);
        int z = (int) Math.floor(oz);
        int stepX = dx > 0 ? 1 : -1;
        int stepY = dy > 0 ? 1 : -1;
        int stepZ = dz > 0 ? 1 : -1;
        double deltaX = dx == 0 ? Double.POSITIVE_INFINITY : Math.abs(1 / dx);
        double deltaY = dy == 0 ? Double.POSITIVE_INFINITY : Math.abs(1 / dy);
        double deltaZ = dz == 0 ? Double.POSITIVE_INFINITY : Math.abs(1 / dz);
        double nextX = dx == 0 ? Double.POSITIVE_INFINITY : ((dx > 0 ? x + 1 : x) - ox) / dx;
        double nextY = dy == 0 ? Double.POSITIVE_INFINITY : ((dy > 0 ? y + 1 : y) - oy) / dy;
        double nextZ = dz == 0 ? Double.POSITIVE_INFINITY : ((dz > 0 ? z + 1 : z) - oz) / dz;
        double travelled = 0;
        while (travelled <= reach) {
            int hit = hull.indexOf(x, y, z);
            if (hit >= 0 && hit != ignore) {
                return hit;
            }
            if (nextX <= nextY && nextX <= nextZ) {
                x += stepX;
                travelled = nextX;
                nextX += deltaX;
            } else if (nextY <= nextZ) {
                y += stepY;
                travelled = nextY;
                nextY += deltaY;
            } else {
                z += stepZ;
                travelled = nextZ;
                nextZ += deltaZ;
            }
        }
        return -1;
    }
}
