package dev.pixelfire.movable.core.motion;

import dev.pixelfire.movable.core.geom.Cells;
import dev.pixelfire.movable.core.geom.Heading;
import dev.pixelfire.movable.core.geom.Hull;

/**
 * The parts of a craft that meet the world, as points around its pivot with forward along +Z.
 *
 * <p>Collision samples one point per exposed block, moved towards its open sides so walls are felt before
 * the block sinks into them, but never out of the block's own cell. A craft is therefore always clear of
 * terrain at the spot it was lifted from. Pitch is ignored: a climbing plane would otherwise catch its tail.
 */
public final class Body {
    private static final double LEAN = 0.4;
    private static final int MAX_FOOT_POINTS = 32;
    private static final double SURFACE = 8.0 / 9.0;
    private static final int SURFACE_SEARCH = 64;

    private final Drive drive;
    private final float[] skinX;
    private final float[] skinY;
    private final float[] skinZ;
    /** The same blocks without the lean, for telling whether something is inside the craft. */
    private final float[] centerX;
    private final float[] centerZ;
    /** Some of the lowest blocks, enough to find the ground with. */
    private final float[] footX;
    private final float[] footZ;
    /** All of them, for finding a step that only one touches. */
    private final float[] soleX;
    private final float[] soleZ;
    private final double height;
    private final double length;
    /** Height of the water surface above the pivot when the craft was launched. */
    private final double draught;

    /**
     * @param pivotX pivot in the hull's cell space
     * @param baseHeading the heading the hull was built at
     */
    public Body(Hull hull, Drive drive, double pivotX, double pivotY, double pivotZ, float baseHeading, double draught) {
        this.drive = drive;
        this.height = hull.height();
        this.draught = draught;
        double sin = Math.sin(Math.toRadians(-baseHeading));
        double cos = Math.cos(Math.toRadians(-baseHeading));
        int[] skin = hull.skin();
        skinX = new float[skin.length];
        skinY = new float[skin.length];
        skinZ = new float[skin.length];
        centerX = new float[skin.length];
        centerZ = new float[skin.length];
        for (int i = 0; i < skin.length; i++) {
            long cell = hull.cell(skin[i]);
            int x = Cells.x(cell);
            int y = Cells.y(cell);
            int z = Cells.z(cell);
            double px = x + 0.5 - pivotX + LEAN * lean(hull, x, y, z, 1, 0);
            double pz = z + 0.5 - pivotZ + LEAN * lean(hull, x, y, z, 0, 1);
            skinX[i] = (float) (px * cos - pz * sin);
            skinY[i] = (float) (y + 0.5 - pivotY);
            skinZ[i] = (float) (px * sin + pz * cos);
            centerX[i] = (float) ((x + 0.5 - pivotX) * cos - (z + 0.5 - pivotZ) * sin);
            centerZ[i] = (float) ((x + 0.5 - pivotX) * sin + (z + 0.5 - pivotZ) * cos);
        }

        int feet = 0;
        for (int i = 0; i < hull.size(); i++) {
            if (Cells.y(hull.cell(i)) == hull.minY) {
                feet++;
            }
        }
        soleX = new float[feet];
        soleZ = new float[feet];
        double front = Double.NEGATIVE_INFINITY;
        double back = Double.POSITIVE_INFINITY;
        int n = 0;
        for (int i = 0; i < hull.size(); i++) {
            long cell = hull.cell(i);
            double px = Cells.x(cell) + 0.5 - pivotX;
            double pz = Cells.z(cell) + 0.5 - pivotZ;
            double fz = px * sin + pz * cos;
            front = Math.max(front, fz + 0.5);
            back = Math.min(back, fz - 0.5);
            if (Cells.y(cell) == hull.minY) {
                int x = Cells.x(cell);
                int z = Cells.z(cell);
                px += LEAN * lean(hull, x, hull.minY, z, 1, 0);
                pz += LEAN * lean(hull, x, hull.minY, z, 0, 1);
                soleX[n] = (float) (px * cos - pz * sin);
                soleZ[n++] = (float) (px * sin + pz * cos);
            }
        }
        this.length = front - back;
        int keep = Math.min(feet, MAX_FOOT_POINTS);
        footX = new float[keep];
        footZ = new float[keep];
        for (int i = 0; i < keep; i++) {
            int from = keep == 1 ? 0 : (int) ((long) i * (feet - 1) / (keep - 1));
            footX[i] = soleX[from];
            footZ[i] = soleZ[from];
        }
    }

    private static int lean(Hull hull, int x, int y, int z, int dx, int dz) {
        int ahead = hull.indexOf(x + dx, y, z + dz) < 0 ? 1 : 0;
        int behind = hull.indexOf(x - dx, y, z - dz) < 0 ? 1 : 0;
        return ahead - behind;
    }

    public double length() {
        return length;
    }

    public int skinSize() {
        return skinX.length;
    }

    /** Whether the craft fits at this pose. */
    public boolean fits(Terrain terrain, double x, double y, double z, float heading) {
        return blocker(terrain, x, y, z, heading) == null;
    }

    /** The first thing in the way of the craft at this pose, or null when it fits. */
    Terrain.Kind blocker(Terrain terrain, double x, double y, double z, float heading) {
        double sin = Math.sin(Math.toRadians(heading));
        double cos = Math.cos(Math.toRadians(heading));
        boolean crafts = terrain.craftsNear();
        for (int i = 0; i < skinX.length; i++) {
            Terrain.Kind kind = blockerAt(terrain, x + skinX[i] * cos - skinZ[i] * sin, y + skinY[i],
                z + skinX[i] * sin + skinZ[i] * cos, skinY[i] < 1, crafts);
            if (kind != null) {
                return kind;
            }
        }
        return null;
    }

    /** How many of the craft's blocks have their middle in something at this pose. Touching does not count. */
    int overlap(Terrain terrain, double x, double y, double z, float heading) {
        double sin = Math.sin(Math.toRadians(heading));
        double cos = Math.cos(Math.toRadians(heading));
        boolean crafts = terrain.craftsNear();
        int count = 0;
        for (int i = 0; i < skinX.length; i++) {
            count += blockerAt(terrain, x + centerX[i] * cos - centerZ[i] * sin, y + skinY[i],
                z + centerX[i] * sin + centerZ[i] * cos, skinY[i] < 1, crafts) == null ? 0 : 1;
        }
        return count;
    }

    private Terrain.Kind blockerAt(Terrain terrain, double x, double y, double z, boolean lowest, boolean crafts) {
        // The lowest level of a train runs through its own rails and their slopes.
        if (!lowest || drive != Drive.RAIL) {
            Terrain.Kind kind = terrain.kind(floor(x), floor(y), floor(z));
            if (drive.blockedBy(kind, lowest)) {
                return kind;
            }
        }
        return crafts && terrain.craftAt(x, y, z) ? Terrain.Kind.CRAFT : null;
    }

    /** Whether most of the craft's feet are over water too deep to stand in. */
    boolean overDeepWater(Terrain terrain, double x, double y, double z, float heading) {
        double sin = Math.sin(Math.toRadians(heading));
        double cos = Math.cos(Math.toRadians(heading));
        int by = floor(y - 0.5);
        int deep = 0;
        for (int i = 0; i < footX.length; i++) {
            int bx = floor(x + footX[i] * cos - footZ[i] * sin);
            int bz = floor(z + footX[i] * sin + footZ[i] * cos);
            if (terrain.kind(bx, by, bz) == Terrain.Kind.WATER && terrain.kind(bx, by - 1, bz) == Terrain.Kind.WATER) {
                deep++;
            }
        }
        return deep * 2 >= footX.length;
    }

    /** Highest ground under the craft no more than {@code up} above it or {@code down} below it, or NaN. */
    double ground(Terrain terrain, double x, double y, double z, float heading, double up, double down) {
        return ground(terrain, footX, footZ, x, y, z, heading, up, down);
    }

    /** Whether any of the lowest blocks would have a step under it here, higher than the craft but within reach. */
    boolean hasStep(Terrain terrain, double x, double y, double z, float heading, double reach) {
        return ground(terrain, soleX, soleZ, x, y, z, heading, reach, 0) > y + 1.0e-6;
    }

    private static double ground(Terrain terrain, float[] footX, float[] footZ, double x, double y, double z,
                                 float heading, double up, double down) {
        double sin = Math.sin(Math.toRadians(heading));
        double cos = Math.cos(Math.toRadians(heading));
        double best = Double.NaN;
        int from = floor(y + up);
        int to = floor(y - down) - 1;
        for (int i = 0; i < footX.length; i++) {
            int bx = floor(x + footX[i] * cos - footZ[i] * sin);
            int bz = floor(z + footX[i] * sin + footZ[i] * cos);
            for (int by = from; by >= to; by--) {
                Terrain.Kind kind = terrain.kind(bx, by, bz);
                if (kind == Terrain.Kind.UNKNOWN) {
                    return y;
                }
                if (kind != Terrain.Kind.SOLID && kind != Terrain.Kind.LOW) {
                    continue;
                }
                double top = by + terrain.top(bx, by, bz);
                if (top <= y + up + 1.0e-6 && top >= y - down - 1.0e-6 && (Double.isNaN(best) || top > best)) {
                    best = top;
                }
                // Whatever is below the first solid block cannot be stood on: that would be inside a wall.
                break;
            }
        }
        return best;
    }

    /** Pivot height at which the craft floats here, or NaN when less than half of it is over water. */
    double floatHeight(Terrain terrain, double x, double y, double z, float heading) {
        double sin = Math.sin(Math.toRadians(heading));
        double cos = Math.cos(Math.toRadians(heading));
        int wet = 0;
        double sum = 0;
        double probe = y + Math.min(draught, height) - 0.5;
        for (int i = 0; i < footX.length; i++) {
            double surface = surface(terrain,
                floor(x + footX[i] * cos - footZ[i] * sin), floor(probe), floor(z + footX[i] * sin + footZ[i] * cos));
            if (!Double.isNaN(surface)) {
                wet++;
                sum += surface;
            }
        }
        return wet * 2 < footX.length ? Double.NaN : sum / wet - Math.min(draught, height);
    }

    private static double surface(Terrain terrain, int x, int y, int z) {
        int at = y;
        if (terrain.kind(x, at, z) != Terrain.Kind.WATER) {
            at--;
            if (terrain.kind(x, at, z) != Terrain.Kind.WATER) {
                return Double.NaN;
            }
        }
        for (int i = 0; i < SURFACE_SEARCH && terrain.kind(x, at + 1, z) == Terrain.Kind.WATER; i++) {
            at++;
        }
        return at + SURFACE;
    }

    static int floor(double value) {
        return (int) Math.floor(value);
    }
}
