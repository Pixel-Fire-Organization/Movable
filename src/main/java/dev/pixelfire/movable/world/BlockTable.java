package dev.pixelfire.movable.world;

import dev.pixelfire.movable.core.motion.Terrain.Kind;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.block.TileState;
import org.bukkit.block.data.BlockData;
import org.bukkit.block.data.Waterlogged;
import org.bukkit.util.BoundingBox;

/** What each block means to a craft, worked out once so that lookups on the move are an array read. */
public final class BlockTable {
    private static final Set<Material> WATERY = Set.of(Material.WATER, Material.BUBBLE_COLUMN,
        Material.KELP, Material.KELP_PLANT, Material.SEAGRASS, Material.TALL_SEAGRASS);

    /** Null where it depends on the block's state. */
    private final Kind[] kinds;
    private final boolean[] craft;
    private final boolean[] data;
    private final Map<BlockData, Double> tops = new HashMap<>();

    public BlockTable(Set<Material> notCraft) {
        Material[] all = Material.values();
        kinds = new Kind[all.length];
        craft = new boolean[all.length];
        data = new boolean[all.length];
        for (Material material : all) {
            if (material.isLegacy() || !material.isBlock()) {
                continue;
            }
            int i = material.ordinal();
            craft[i] = !material.isAir() && !WATERY.contains(material) && material != Material.LAVA
                && material != Material.MOVING_PISTON && !notCraft.contains(material);
            data[i] = material.createBlockData().createBlockState() instanceof TileState;
            if (WATERY.contains(material)) {
                kinds[i] = Kind.WATER;
            } else if (material == Material.LAVA) {
                kinds[i] = Kind.LAVA;
            } else if (material.isAir()) {
                kinds[i] = Kind.OPEN;
            } else if (material.isOccluding()) {
                kinds[i] = Kind.SOLID;
            }
        }
    }

    public boolean isCraft(Material material) {
        return craft[material.ordinal()];
    }

    /** Whether blocks of this material keep data of their own, like a chest or a sign. */
    public boolean holdsData(Material material) {
        return data[material.ordinal()];
    }

    /** Kind of a block, or null when {@link #kind(BlockData, Location)} is needed to tell. */
    Kind kind(Material material) {
        return kinds[material.ordinal()];
    }

    Kind kind(BlockData data, Location at) {
        double top = top(data, at);
        if (top > 0) {
            return top < 0.5 ? Kind.LOW : Kind.SOLID;
        }
        return data instanceof Waterlogged wet && wet.isWaterlogged() ? Kind.WATER : Kind.OPEN;
    }

    double top(BlockData data, Location at) {
        return data.getMaterial().isOccluding() ? 1 : tops.computeIfAbsent(data, d -> measure(d, at));
    }

    /** The location only matters to shapes that vary by position, like bamboo, where any answer will do. */
    private static double measure(BlockData data, Location at) {
        double top = 0;
        for (BoundingBox box : data.getCollisionShape(at).getBoundingBoxes()) {
            top = Math.max(top, box.getMaxY());
        }
        return top;
    }
}
