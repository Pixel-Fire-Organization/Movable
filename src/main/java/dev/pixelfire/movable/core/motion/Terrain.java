package dev.pixelfire.movable.core.motion;

/** What a craft can feel of the world. Lookups happen many times a tick and must not load anything. */
public interface Terrain {
    enum Kind {
        /** Nothing in the way: air, plants, torches. */
        OPEN,
        WATER,
        LAVA,
        SOLID,
        /** Solid but lower than half a block, such as carpet: something to roll over, not into. */
        LOW,
        /** Not loaded, or outside the world. Crafts wait at it. */
        UNKNOWN
    }

    Kind kind(int x, int y, int z);

    /** Height of the walkable top of a solid block within its cell, normally 1. */
    double top(int x, int y, int z);

    /** The rail at this position, or null. */
    RailShape rail(int x, int y, int z);
}
