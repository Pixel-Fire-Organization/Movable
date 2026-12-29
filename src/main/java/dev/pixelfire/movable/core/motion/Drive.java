package dev.pixelfire.movable.core.motion;

/** The ways a craft can move. */
public enum Drive {
    LAND, WATER, SUBMARINE, HOVER, PLANE, RAIL;

    public boolean floats() {
        return this == WATER || this == SUBMARINE;
    }

    boolean blockedBy(Terrain.Kind kind, boolean lowestLevel) {
        return switch (kind) {
            case OPEN, LOW -> false;
            case SOLID, UNKNOWN, LAVA, EDGE, CRAFT -> true;
            case WATER -> switch (this) {
                case WATER, SUBMARINE -> false;
                case LAND, PLANE, RAIL -> !lowestLevel;
                case HOVER -> true;
            };
        };
    }
}
