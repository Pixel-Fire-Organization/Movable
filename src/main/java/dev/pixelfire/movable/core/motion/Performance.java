package dev.pixelfire.movable.core.motion;

/** How a type of craft handles. Speeds are blocks per second, angles are degrees. */
public record Performance(
    Drive drive,
    Throttle throttle,
    double maxSpeed,
    double reverseSpeed,
    double acceleration,
    double braking,
    double drag,
    double turnRate,
    double verticalSpeed,
    double climb,
    double takeoffSpeed,
    double maxPitch) {

    public enum Throttle { HOLD, LEVER }
}
