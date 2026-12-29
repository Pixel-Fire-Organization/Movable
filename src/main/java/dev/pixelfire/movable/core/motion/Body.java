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
    private final float[] footX;
    private final float[] footZ;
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
        }

        int feet = 0;
        for (int i = 0; i < hull.size(); i++) {
            if (Cells.y(hull.cell(i)) == hull.minY) {
                feet++;
            }
        }
        double[] allX = new double[feet];
        double[] allZ = new double[feet];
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
                allX[n] = px * cos - pz * sin;
                allZ[n++] = px * sin + pz * cos;
            }
        }
        this.length = front - back;
        int keep = Math.min(feet, MAX_FOOT_POINTS);
        footX = new float[keep];
        footZ = new float[keep];
        for (int i = 0; i < keep; i++) {
            int from = keep == 1 ? 0 : (int) ((long) i * (feet - 1) / (keep - 1));
            footX[i] = (float) allX[from];
            footZ[i] = (float) allZ[from];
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
        double sin = Math.sin(Math.toRadians(heading));
        double cos = Math.cos(Math.toRadians(heading));
        for (int i = 0; i < skinX.length; i++) {
            boolean lowest = skinY[i] < 1;
            if (lowest && drive == Drive.RAIL) {
                continue;
            }
            int bx = floor(x + skinX[i] * cos - skinZ[i] * sin);
            int by = floor(y + skinY[i]);
            int bz = floor(z + skinX[i] * sin + skinZ[i] * cos);
            if (drive.blockedBy(terrain.kind(bx, by, bz), lowest)) {
                return false;
            }
        }
        return true;
    }

    /** Highest ground under the craft no more than {@code up} above it or {@code down} below it, or NaN. */
    double ground(Terrain terrain, double x, double y, double z, float heading, double up, double down) {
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
                if (top <= y + up + 1.0e-6 && top >= y - down - 1.0e-6) {
                    if (Double.isNaN(best) || top > best) {
                        best = top;
                    }
                    break;
                }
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
