package dev.pixelfire.movable.core.motion;

/** Where a craft is and how it is moving. Speeds here are blocks per tick. */
public final class Motion {
    public double x;
    public double y;
    public double z;
    public float heading;
    public float pitch;
    public double speed;
    public double climbSpeed;
    /** Lever position from -1 to 1. */
    public double lever;
    /** The lever has just come back to neutral and stays there until the key is let go. */
    boolean leverCaught;
    public boolean airborne;
    /** Set for one tick when something stopped the craft. */
    public Obstacle obstacle = Obstacle.NONE;

    public enum Obstacle { NONE, TERRAIN, SHALLOW, DEEP, END_OF_TRACK, LOADING }

    public Motion(double x, double y, double z, float heading) {
        this.x = x;
        this.y = y;
        this.z = z;
        this.heading = heading;
    }

    public boolean still() {
        return speed == 0 && climbSpeed == 0 && !airborne;
    }
}
