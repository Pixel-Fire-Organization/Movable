package dev.pixelfire.movable.craft;

import dev.pixelfire.movable.core.geom.Cells;
import dev.pixelfire.movable.core.store.CraftRecord;
import dev.pixelfire.movable.core.store.CraftRecord.Site;
import dev.pixelfire.movable.storage.BlockEntities;
import java.io.IOException;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.BlockState;
import org.bukkit.block.Container;
import org.bukkit.block.Chest;
import org.bukkit.block.data.BlockData;
import org.bukkit.block.data.Waterlogged;
import org.bukkit.block.structure.StructureRotation;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;

/** The blocks of a craft that is out of the world, and how to put them back. */
final class Blocks {
    final long[] cells;
    final BlockData[] data;
    /** Block entities by cell index, detached from the world. */
    final Map<Integer, BlockState> tiles = new HashMap<>();
    /** Contents that replace what is in {@link #tiles}. */
    final Map<Integer, ItemStack[]> cargo = new HashMap<>();

    Blocks(long[] cells, BlockData[] data) {
        this.cells = cells;
        this.data = data;
    }

    /** @throws IOException when the record cannot be read by this server */
    static Blocks from(CraftRecord record) throws IOException {
        BlockData[] palette = new BlockData[record.palette.length];
        for (int i = 0; i < palette.length; i++) {
            try {
                palette[i] = Bukkit.createBlockData(record.palette[i]);
            } catch (IllegalArgumentException e) {
                throw new IOException("unknown block " + record.palette[i], e);
            }
        }
        BlockData[] data = new BlockData[record.cells.length];
        for (int i = 0; i < data.length; i++) {
            data[i] = palette[record.blocks[i]];
        }
        Blocks blocks = new Blocks(record.cells, data);
        if (record.payload != null) {
            for (Map.Entry<Integer, byte[]> tile : record.payload.tiles().entrySet()) {
                blocks.tiles.put(tile.getKey(), BlockEntities.load(tile.getValue()));
            }
            for (Map.Entry<Integer, byte[]> items : record.payload.cargo().entrySet()) {
                blocks.cargo.put(items.getKey(), ItemStack.deserializeItemsFromBytes(items.getValue()));
            }
        }
        return blocks;
    }

    void describe(CraftRecord record) {
        Map<String, Integer> palette = new LinkedHashMap<>();
        Map<BlockData, Integer> seen = new HashMap<>();
        int[] blocks = new int[data.length];
        for (int i = 0; i < data.length; i++) {
            blocks[i] = seen.computeIfAbsent(data[i],
                d -> palette.computeIfAbsent(d.getAsString(), s -> palette.size()));
        }
        record.cells = cells;
        record.palette = palette.keySet().toArray(String[]::new);
        record.blocks = blocks;
    }

    static Block at(World world, Site site, long cell) {
        long turned = Cells.turn(cell, site.quarters());
        return world.getBlockAt(
            site.x() + Cells.x(turned), site.y() + Cells.y(turned), site.z() + Cells.z(turned));
    }

    /** Whether a craft may be put where this block is. */
    static boolean replaceable(Block block) {
        Material material = block.getType();
        return material.isAir() || material == Material.WATER || material != Material.LAVA && block.isReplaceable();
    }

    /** Puts one block back, turned as the site is, without updating its surroundings. */
    void place(int i, World world, Site site) {
        if (data[i].getMaterial().isAir()) {
            return;
        }
        Block block = at(world, site, cells[i]);
        BlockData turned = data[i].clone();
        turned.rotate(switch (site.quarters()) {
            case 1 -> StructureRotation.CLOCKWISE_90;
            case 2 -> StructureRotation.CLOCKWISE_180;
            case 3 -> StructureRotation.COUNTERCLOCKWISE_90;
            default -> StructureRotation.NONE;
        });
        if (turned instanceof Waterlogged wet) {
            wet.setWaterlogged(wet.isWaterlogged() && block.getType() == Material.WATER);
        }
        BlockState tile = tiles.get(i);
        if (tile == null) {
            block.setBlockData(turned, false);
            return;
        }
        BlockState moved = tile.copy(block.getLocation());
        moved.setBlockData(turned);
        moved.update(true, false);
        ItemStack[] items = cargo.get(i);
        if (items != null && block.getState(false) instanceof Container container) {
            Inventory inventory = container instanceof Chest chest ? chest.getBlockInventory() : container.getInventory();
            inventory.setContents(items);
        }
    }
}
