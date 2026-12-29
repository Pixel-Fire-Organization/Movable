package dev.pixelfire.movable.craft;

import dev.pixelfire.movable.core.motion.RailShape;
import dev.pixelfire.movable.core.motion.Terrain;
import dev.pixelfire.movable.world.WorldTerrain;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;

/** The world as one craft feels it: the blocks in it, and the other crafts that are not blocks at present. */
final class Surroundings implements Terrain {
    private static final double MARGIN = 4;

    private final WorldTerrain world;
    private final List<Craft> near = new ArrayList<>();

    Surroundings(WorldTerrain world) {
        this.world = world;
    }

    /** Must be called every tick before the craft moves. */
    void look(Craft self, Collection<Craft> all) {
        near.clear();
        for (Craft other : all) {
            if (other == self || !other.isAfloat() || !other.world.equals(self.world)) {
                continue;
            }
            double reach = self.radius() + other.radius() + MARGIN;
            double dx = other.motion.x - self.motion.x;
            double dy = other.motion.y - self.motion.y;
            double dz = other.motion.z - self.motion.z;
            if (dx * dx + dy * dy + dz * dz < reach * reach) {
                near.add(other);
            }
        }
    }

    @Override
    public Kind kind(int x, int y, int z) {
        return world.kind(x, y, z);
    }

    @Override
    public double top(int x, int y, int z) {
        return world.top(x, y, z);
    }

    @Override
    public RailShape rail(int x, int y, int z) {
        return world.rail(x, y, z);
    }

    @Override
    public boolean craftsNear() {
        return !near.isEmpty();
    }

    @Override
    public boolean craftAt(double x, double y, double z) {
        for (Craft craft : near) {
            if (craft.occupies(x, y, z)) {
                return true;
            }
        }
        return false;
    }
}
