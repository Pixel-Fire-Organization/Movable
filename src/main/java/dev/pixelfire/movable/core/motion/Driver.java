package dev.pixelfire.movable.core.motion;

import dev.pixelfire.movable.core.geom.Heading;
import dev.pixelfire.movable.core.motion.Motion.Obstacle;
import dev.pixelfire.movable.core.motion.Performance.Throttle;

/** Moves one craft one tick at a time. Reads the world through {@link Terrain} and changes only its {@link Motion}. */
public final class Driver {
    private static final double TICKS = 20;
    private static final double GRAVITY = 0.04;
    private static final double MAX_FALL = 0.9;
    private static final double RISE = 0.5;
    private static final double SETTLE = 0.1;
    private static final double LEVER_STEP = 0.025;
    private static final double AT_REST = 0.002;
    private static final double MAX_STEP = 0.9;
    private static final double STALL_SHARE = 0.75;
    private static final float PITCH_STEP = 1.5f;
    private static final double BOGIE_SPREAD = 0.6;

    private final Performance spec;
    private final Body body;
    private final Terrain terrain;
    private final RailTrack track;
    private final double bogies;
    private final double railClearance;
    private double travelled;

    /**
     * @param track the rails under the craft, or null for everything but trains
     * @param railClearance height of the pivot above the rail
     */
    public Driver(Performance spec, Body body, Terrain terrain, RailTrack track, double railClearance) {
        this.spec = spec;
        this.body = body;
        this.terrain = terrain;
        this.track = track;
        this.railClearance = railClearance;
        this.bogies = Math.max(1, body.length() * BOGIE_SPREAD);
    }

    /** @param powered false when out of fuel: the craft can steer, brake and coast but not pull */
    public void tick(Motion m, Controls c, boolean powered) {
        m.obstacle = Obstacle.NONE;
        if (c.push() == 0) {
            m.leverCaught = false;
        }
        if (m.still() && m.lever == 0 && c.equals(Controls.NONE)) {
            return;
        }
        switch (spec.drive()) {
            case LAND -> {
                throttle(m, c, powered, c.up());
                float heading = steered(m, c, true);
                roll(m, heading, spec.climb());
            }
            case WATER -> {
                throttle(m, c, powered, c.up());
                sail(m, steered(m, c, true));
            }
            case SUBMARINE, HOVER -> {
                throttle(m, c, powered, false);
                hover(m, c, steered(m, c, false), powered);
            }
            case PLANE -> {
                throttle(m, c, powered, false);
                fly(m, c);
            }
            case RAIL -> {
                throttle(m, c, powered, c.up());
                rail(m);
            }
        }
    }

    private void throttle(Motion m, Controls c, boolean powered, boolean handbrake) {
        double max = spec.maxSpeed() / TICKS;
        double reverse = spec.reverseSpeed() / TICKS;
        double pull = spec.acceleration() / TICKS / TICKS;
        double brake = spec.braking() / TICKS / TICKS;
        double drag = spec.drag() / TICKS / TICKS;
        double target;
        if (spec.throttle() == Throttle.LEVER) {
            double lowest = reverse > 0 ? -1 : 0;
            moveLever(m, c.push(), lowest);
            if (handbrake) {
                m.lever = 0;
            }
            target = m.lever >= 0 ? m.lever * max : m.lever * reverse;
        } else {
            target = c.push() > 0 ? max : c.push() < 0 ? -reverse : 0;
        }
        if (handbrake) {
            m.speed = approach(m.speed, 0, brake);
        } else if (!powered || target == 0) {
            m.speed = approach(m.speed, 0, target * m.speed < 0 ? brake : drag);
        } else if (target * m.speed < 0) {
            m.speed = approach(m.speed, 0, brake);
        } else {
            m.speed = approach(m.speed, target, Math.abs(target) > Math.abs(m.speed) ? pull : drag);
        }
        if (target == 0 && Math.abs(m.speed) < AT_REST) {
            m.speed = 0;
        }
    }

    /** Neutral has a notch, so that easing off to stop does not slip into reverse. */
    private static void moveLever(Motion m, int push, double lowest) {
        if (push == 0 || m.leverCaught) {
            return;
        }
        double before = m.lever;
        m.lever = Math.clamp(before + push * LEVER_STEP, lowest, 1);
        if (before * push < 0 && (m.lever * push >= 0 || Math.abs(m.lever) < LEVER_STEP / 2)) {
            m.lever = 0;
            m.leverCaught = true;
        }
    }

    private float steered(Motion m, Controls c, boolean needsWay) {
        double rate = spec.turnRate() / TICKS * c.steer();
        if (needsWay) {
            double grip = Math.min(1, Math.abs(m.speed) / (0.3 * spec.maxSpeed() / TICKS));
            rate *= grip * Math.signum(m.speed);
        }
        return Heading.wrap((float) (m.heading + rate));
    }

    /** Along the ground, up steps, over ledges. */
    private void roll(Motion m, float heading, double climb) {
        advance(m, heading, climb);
        double ground = body.ground(terrain, m.x, m.y, m.z, m.heading, climb, MAX_FALL);
        if (!Double.isNaN(ground) && ground >= m.y) {
            double y = Math.min(ground, m.y + RISE);
            if (y > m.y && free(m, m.x, y, m.z, m.heading)) {
                m.y = y;
            }
            m.climbSpeed = 0;
            m.airborne = false;
            return;
        }
        m.climbSpeed = Math.max(m.climbSpeed - GRAVITY, -MAX_FALL);
        double y = m.y + m.climbSpeed;
        if (!Double.isNaN(ground) && y <= ground) {
            m.y = ground;
            m.climbSpeed = 0;
            m.airborne = false;
        } else if (free(m, m.x, y, m.z, m.heading)) {
            m.y = y;
            m.airborne = true;
        } else {
            m.climbSpeed = 0;
            m.airborne = false;
        }
    }

    /** Turns and moves at the current speed in steps short enough not to jump through a wall. */
    private void advance(Motion m, float heading, double climb) {
        boolean avoidDeep = climb > 0 && !m.airborne && !body.overDeepWater(terrain, m.x, m.y, m.z, m.heading);
        if (heading != m.heading) {
            if (free(m, m.x, m.y, m.z, heading)) {
                m.heading = heading;
            } else if (m.obstacle != Obstacle.LOADING) {
                m.obstacle = Obstacle.TERRAIN;
            }
        }
        double left = Math.abs(m.speed);
        double way = Math.signum(m.speed);
        double fx = Heading.forwardX(m.heading) * way;
        double fz = Heading.forwardZ(m.heading) * way;
        while (left > 0) {
            double step = Math.min(left, MAX_STEP);
            left -= step;
            double nx = m.x + fx * step;
            double nz = m.z + fz * step;
            if (free(m, nx, m.y, nz, m.heading)) {
                if (avoidDeep && body.overDeepWater(terrain, nx, m.y, nz, m.heading)) {
                    m.speed = 0;
                    m.lever = 0;
                    m.obstacle = Obstacle.DEEP;
                    return;
                }
                m.x = nx;
                m.z = nz;
                continue;
            }
            if (m.obstacle == Obstacle.LOADING) {
                // Keep the speed and the lever: this is not something the craft ran into.
                return;
            }
            if (climb > 0 && stepUp(m, nx, nz, climb)) {
                continue;
            }
            m.speed = 0;
            m.lever = 0;
            m.obstacle = Obstacle.TERRAIN;
            return;
        }
    }

    /**
     * Whether the craft may be at this pose. One that already has something inside it, because a block was
     * placed or another craft came to be there, may move as long as that does not make it worse.
     */
    private boolean free(Motion m, double x, double y, double z, float heading) {
        Terrain.Kind blocker = body.blocker(terrain, x, y, z, heading);
        if (blocker == null) {
            return true;
        }
        if (blocker == Terrain.Kind.UNKNOWN) {
            m.obstacle = Obstacle.LOADING;
            return false;
        }
        int now = body.overlap(terrain, m.x, m.y, m.z, m.heading);
        return now > 0 && body.overlap(terrain, x, y, z, heading) <= now;
    }

    private boolean stepUp(Motion m, double nx, double nz, double climb) {
        if (!body.hasStep(terrain, nx, m.y, nz, m.heading, climb)) {
            return false;
        }
        for (double up = RISE; up <= climb; up += RISE) {
            if (free(m, nx, m.y + up, nz, m.heading)) {
                double y = m.y + Math.min(up, RISE);
                if (up > RISE) {
                    // Too high for one tick: rise on the spot first and keep the speed.
                    if (!free(m, m.x, y, m.z, m.heading)) {
                        return false;
                    }
                } else {
                    m.x = nx;
                    m.z = nz;
                }
                m.y = y;
                return true;
            }
        }
        return false;
    }

    private void sail(Motion m, float heading) {
        double x = m.x;
        double z = m.z;
        float before = m.heading;
        advance(m, heading, 0);
        double y = body.floatHeight(terrain, m.x, m.y, m.z, m.heading);
        if (Double.isNaN(y)) {
            m.x = x;
            m.z = z;
            m.heading = before;
            m.speed = 0;
            m.lever = 0;
            m.obstacle = Obstacle.SHALLOW;
            return;
        }
        double next = m.y + Math.clamp(y - m.y, -SETTLE, SETTLE);
        if (free(m, m.x, next, m.z, m.heading)) {
            m.y = next;
        }
    }

    private void hover(Motion m, Controls c, float heading, boolean powered) {
        double x = m.x;
        double z = m.z;
        advance(m, heading, 0);
        double wanted = powered || c.lift() < 0 ? c.lift() * spec.verticalSpeed() / TICKS : 0;
        m.climbSpeed = approach(m.climbSpeed, wanted, spec.verticalSpeed() / TICKS / 10);
        double y = m.y + m.climbSpeed;
        if (spec.drive() == Drive.SUBMARINE) {
            double highest = body.floatHeight(terrain, m.x, m.y, m.z, m.heading);
            if (Double.isNaN(highest)) {
                m.x = x;
                m.z = z;
                m.speed = 0;
                m.lever = 0;
                m.climbSpeed = Math.min(m.climbSpeed, 0);
                m.obstacle = Obstacle.SHALLOW;
                return;
            }
            y = Math.min(y, highest);
        }
        if (y == m.y) {
            m.climbSpeed = 0;
        } else if (free(m, m.x, y, m.z, m.heading)) {
            m.y = y;
        } else {
            m.climbSpeed = 0;
            m.obstacle = Obstacle.TERRAIN;
        }
    }

    private void fly(Motion m, Controls c) {
        double takeoff = spec.takeoffSpeed() / TICKS;
        if (!m.airborne) {
            if (c.lift() > 0 && m.speed >= takeoff
                && free(m, m.x, m.y + RISE, m.z, m.heading)) {
                m.airborne = true;
                m.y += RISE;
                m.pitch = -PITCH_STEP;
            } else {
                m.pitch = 0;
                roll(m, steered(m, c, true), spec.climb());
                return;
            }
        }
        boolean stalled = m.speed < takeoff * STALL_SHARE;
        float highest = (float) spec.maxPitch();
        float wanted = stalled ? highest : -c.lift() * highest;
        m.pitch = (float) approach(m.pitch, wanted, PITCH_STEP);
        double slope = Math.sin(Math.toRadians(-m.pitch));
        // Climbing costs speed and diving gives it back.
        m.speed = Math.max(0, m.speed - slope * GRAVITY / 4);
        m.climbSpeed = stalled ? Math.max(m.climbSpeed - GRAVITY, -MAX_FALL) : slope * m.speed;

        double level = m.speed;
        m.speed = level * Math.cos(Math.toRadians(m.pitch));
        advance(m, steered(m, c, true), 0);
        m.speed = m.obstacle == Obstacle.TERRAIN && m.speed == 0 ? 0 : level;
        if (m.obstacle == Obstacle.LOADING) {
            return;
        }

        double y = m.y + m.climbSpeed;
        double ground = m.climbSpeed > 0 ? Double.NaN
            : body.ground(terrain, m.x, m.y, m.z, m.heading, 0.5, MAX_FALL);
        if (!Double.isNaN(ground) && y <= ground) {
            m.y = ground;
            m.airborne = false;
            m.climbSpeed = 0;
            m.pitch = 0;
        } else if (free(m, m.x, y, m.z, m.heading)) {
            m.y = y;
        } else {
            m.climbSpeed = 0;
            if (m.pitch < 0) {
                m.pitch = 0;
            }
        }
    }

    private void rail(Motion m) {
        double next = travelled + m.speed;
        RailTrack.Point front = track.at(terrain, next + bogies / 2);
        boolean loading = track.unloaded();
        RailTrack.Point rear = track.at(terrain, next - bogies / 2);
        if (front == null || rear == null) {
            if (loading || track.unloaded()) {
                m.obstacle = Obstacle.LOADING;
                return;
            }
            m.obstacle = Obstacle.END_OF_TRACK;
        } else {
            double x = (front.x() + rear.x()) / 2;
            double y = (front.y() + rear.y()) / 2 + railClearance;
            double z = (front.z() + rear.z()) / 2;
            double dx = front.x() - rear.x();
            double dz = front.z() - rear.z();
            float heading = Heading.of(dx, dz);
            if (free(m, x, y, z, heading)) {
                travelled = next;
                m.x = x;
                m.y = y;
                m.z = z;
                m.heading = heading;
                m.pitch = (float) -Math.toDegrees(Math.atan2(front.y() - rear.y(), Math.sqrt(dx * dx + dz * dz)));
                track.trim(next - bogies, next + bogies);
                return;
            }
            if (m.obstacle == Obstacle.LOADING) {
                return;
            }
            m.obstacle = Obstacle.TERRAIN;
        }
        m.speed = 0;
        m.lever = 0;
    }

    private static double approach(double from, double to, double step) {
        return from < to ? Math.min(to, from + step) : Math.max(to, from - step);
    }
}
