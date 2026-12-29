package dev.pixelfire.movable.core.geom;

/** Yaw arithmetic. Yaw is in degrees: 0 looks along +Z, 90 along -X, as the game defines it. */
public final class Heading {
    private Heading() {
    }

    public static double forwardX(float yaw) {
        return -Math.sin(Math.toRadians(yaw));
    }

    public static double forwardZ(float yaw) {
        return Math.cos(Math.toRadians(yaw));
    }

    public static float wrap(float yaw) {
        float wrapped = yaw % 360f;
        if (wrapped >= 180f) {
            wrapped -= 360f;
        } else if (wrapped < -180f) {
            wrapped += 360f;
        }
        return wrapped;
    }

    public static float of(double dx, double dz) {
        return (float) Math.toDegrees(Math.atan2(-dx, dz));
    }

    /** Nearest whole number of quarter turns, from 0 to 3. */
    public static int quarters(float yaw) {
        return Math.floorMod(Math.round(yaw / 90f), 4);
    }
}
