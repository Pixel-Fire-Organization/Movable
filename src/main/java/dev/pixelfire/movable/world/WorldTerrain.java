package dev.pixelfire.movable.world;

import dev.pixelfire.movable.core.motion.RailShape;
import dev.pixelfire.movable.core.motion.Terrain;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.WorldBorder;
import org.bukkit.block.data.Rail;

/**
 * A world as crafts feel it. Never loads a chunk on the main thread: a missing one is asked for in the
 * background, generated if need be, and reads as {@link Kind#UNKNOWN} until it arrives.
 */
public final class WorldTerrain implements Terrain {
    private final World world;
    private final BlockTable table;
    private final int minY;
    private final int maxY;
    private final LongOpenHashSet requested = new LongOpenHashSet();
    private int chunkX;
    private int chunkZ;
    private boolean loaded;
    private double west;
    private double east;
    private double north;
    private double south;

    public WorldTerrain(World world, BlockTable table) {
        this.world = world;
        this.table = table;
        this.minY = world.getMinHeight();
        this.maxY = world.getMaxHeight();
        beginTick();
    }

    /** Must be called every tick before use: chunks may have been unloaded since the last one. */
    public void beginTick() {
        loaded = false;
        WorldBorder border = world.getWorldBorder();
        Location center = border.getCenter();
        double half = border.getSize() / 2;
        west = center.getX() - half;
        east = center.getX() + half;
        north = center.getZ() - half;
        south = center.getZ() + half;
    }

    /** Asks for the chunk at this place, if it is missing, so that it is there when a craft arrives. */
    public void prepare(double x, double z) {
        if (x >= west && x < east && z >= north && z < south) {
            ready((int) Math.floor(x), (int) Math.floor(z));
        }
    }

    private boolean ready(int x, int z) {
        int cx = x >> 4;
        int cz = z >> 4;
        if (loaded && cx == chunkX && cz == chunkZ) {
            return true;
        }
        if (!world.isChunkLoaded(cx, cz)) {
            request(cx, cz);
            return false;
        }
        chunkX = cx;
        chunkZ = cz;
        loaded = true;
        return true;
    }

    private void request(int cx, int cz) {
        long key = (long) cx << 32 | cz & 0xFFFFFFFFL;
        if (requested.add(key)) {
            world.getChunkAtAsync(cx, cz).whenComplete((chunk, error) -> requested.remove(key));
        }
    }

    @Override
    public Kind kind(int x, int y, int z) {
        if (y >= maxY || y < minY || x < west || x + 1 > east || z < north || z + 1 > south) {
            return Kind.EDGE;
        }
        if (!ready(x, z)) {
            return Kind.UNKNOWN;
        }
        Kind kind = table.kind(world.getType(x, y, z));
        return kind != null ? kind : table.kind(world.getBlockData(x, y, z), new Location(world, x, y, z));
    }

    @Override
    public double top(int x, int y, int z) {
        return table.top(world.getBlockData(x, y, z), new Location(world, x, y, z));
    }

    @Override
    public RailShape rail(int x, int y, int z) {
        if (y >= maxY || y < minY || !ready(x, z)) {
            return null;
        }
        return world.getBlockData(x, y, z) instanceof Rail rail ? RailShape.valueOf(rail.getShape().name()) : null;
    }
}
