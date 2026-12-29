package dev.pixelfire.movable.core.motion;

import java.util.ArrayList;
import java.util.List;

/**
 * The line a train runs along, measured in blocks from where it was put on the rails. Rails are read as
 * the train needs them, in both directions, and dropped once well out of reach, so switches are read when
 * the train gets to them and a long journey does not grow the line.
 */
public final class RailTrack {
    private static final double KEEP = 48;

    /** A point on the line. */
    public record Point(double x, double y, double z) {
    }

    private record Rail(int x, int y, int z, RailShape.End rear, RailShape.End front, double start, double end) {
        Point point(double at) {
            double part = (at - start) / (end - start);
            Point a = edge(rear);
            Point b = edge(front);
            return new Point(a.x + (b.x - a.x) * part, a.y + (b.y - a.y) * part, a.z + (b.z - a.z) * part);
        }

        private Point edge(RailShape.End end) {
            return new Point(
                x + 0.5 + end.side().dx * 0.5, y + (end.high() ? 1 : 0), z + 0.5 + end.side().dz * 0.5);
        }
    }

    private final List<Rail> rails = new ArrayList<>();
    private boolean unloaded;

    private RailTrack() {
    }

    /** Starts a line on the rail at this position, or null when there is none. Forward is the nearer way. */
    public static RailTrack start(Terrain terrain, int x, int y, int z, double forwardX, double forwardZ) {
        RailShape shape = terrain.rail(x, y, z);
        if (shape == null) {
            return null;
        }
        double first = shape.first.side().dx * forwardX + shape.first.side().dz * forwardZ;
        double second = shape.second.side().dx * forwardX + shape.second.side().dz * forwardZ;
        RailShape.End front = first >= second ? shape.first : shape.second;
        RailTrack track = new RailTrack();
        double half = shape.length() / 2;
        track.rails.add(new Rail(x, y, z, shape.other(front), front, -half, half));
        return track;
    }

    /** Whether the last {@link #at} found no rail because the world there is not loaded yet. */
    boolean unloaded() {
        return unloaded;
    }

    /** The point this far along the line, or null when the rails do not reach that far. */
    public Point at(Terrain terrain, double distance) {
        unloaded = false;
        while (rails.getLast().end < distance) {
            Rail tip = rails.getLast();
            Rail next = next(terrain, tip, tip.front, true);
            if (next == null) {
                return null;
            }
            rails.add(next);
        }
        while (rails.getFirst().start > distance) {
            Rail tip = rails.getFirst();
            Rail next = next(terrain, tip, tip.rear, false);
            if (next == null) {
                return null;
            }
            rails.addFirst(next);
        }
        for (Rail rail : rails) {
            if (distance <= rail.end) {
                return rail.point(distance);
            }
        }
        throw new IllegalStateException("line does not cover " + distance);
    }

    /** Drops rails well outside this stretch. */
    public void trim(double from, double to) {
        while (rails.size() > 1 && rails.getLast().start > to + KEEP) {
            rails.removeLast();
        }
        while (rails.size() > 1 && rails.getFirst().end < from - KEEP) {
            rails.removeFirst();
        }
    }

    int size() {
        return rails.size();
    }

    private Rail next(Terrain terrain, Rail tip, RailShape.End out, boolean forwards) {
        int x = tip.x + out.side().dx;
        int z = tip.z + out.side().dz;
        int y = tip.y + (out.high() ? 1 : 0);
        if (terrain.kind(x, y, z) == Terrain.Kind.UNKNOWN) {
            unloaded = true;
            return null;
        }
        RailShape.Side from = out.side().opposite();
        RailShape shape = terrain.rail(x, y, z);
        RailShape.End in = shape == null ? null : shape.end(from, false);
        if (in == null) {
            // A slope leading down starts one block lower, with its high end towards us.
            y--;
            shape = terrain.rail(x, y, z);
            in = shape == null ? null : shape.end(from, true);
        }
        if (in == null) {
            return null;
        }
        RailShape.End far = shape.other(in);
        double length = shape.length();
        return forwards
            ? new Rail(x, y, z, in, far, tip.end, tip.end + length)
            : new Rail(x, y, z, far, in, tip.start - length, tip.start);
    }
}
