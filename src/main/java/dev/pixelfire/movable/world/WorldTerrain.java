package dev.pixelfire.movable.world;

import dev.pixelfire.movable.core.motion.RailShape;
import dev.pixelfire.movable.core.motion.Terrain;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.block.data.Rail;

/**
 * A world as crafts feel it. Never loads a chunk on the main thread: a missing one is asked for in the
 * background and reads as {@link Kind#UNKNOWN} until it arrives.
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

    public WorldTerrain(World world, BlockTable table) {
        this.world = world;
        this.table = table;
        this.minY = world.getMinHeight();
        this.maxY = world.getMaxHeight();
    }

    /** Must be called every tick before use: chunks may have been unloaded since the last one. */
    public void beginTick() {
        loaded = false;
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
        if (y >= maxY || y < minY || !ready(x, z)) {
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
