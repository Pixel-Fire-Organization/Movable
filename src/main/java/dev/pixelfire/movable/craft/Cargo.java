package dev.pixelfire.movable.craft;

import dev.pixelfire.movable.core.geom.Cells;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.block.Barrel;
import org.bukkit.block.BlockFace;
import org.bukkit.block.BlockState;
import org.bukkit.block.Container;
import org.bukkit.block.data.BlockData;
import org.bukkit.block.data.type.Chest;
import org.bukkit.entity.HumanEntity;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.ItemType;
import org.bukkit.loot.Lootable;

/** The chests and barrels of a craft while it is out of the world. */
final class Cargo {
    private static final int HALF = 27;

    /** One chest, barrel or pair of chests. Slots run through the cells in order. */
    static final class Hold implements InventoryHolder {
        final Craft craft;
        private final int[] cells;
        private Inventory inventory;

        private Hold(Craft craft, int[] cells) {
            this.craft = craft;
            this.cells = cells;
        }

        @Override
        public Inventory getInventory() {
            return inventory;
        }
    }

    private final Craft craft;
    private final Map<Integer, Hold> holds = new HashMap<>();

    Cargo(Craft craft) {
        this.craft = craft;
    }

    /** Whether this block opens like a chest. */
    boolean isHold(int cell) {
        BlockState state = craft.blocks.tiles.get(cell);
        return state instanceof org.bukkit.block.Chest || state instanceof Barrel;
    }

    /** The hold at this block, or null when it is locked or not a hold. */
    Hold hold(int cell) {
        Hold known = holds.get(cell);
        if (known != null) {
            return known;
        }
        if (!isHold(cell) || sealed(cell)) {
            return null;
        }
        int other = partner(cell);
        int[] cells = other < 0 ? new int[] {cell}
            : ((Chest) craft.blocks.data[cell]).getType() == Chest.Type.RIGHT
                ? new int[] {cell, other} : new int[] {other, cell};
        if (other >= 0 && sealed(other)) {
            return null;
        }
        Hold hold = new Hold(craft, cells);
        hold.inventory = Bukkit.createInventory(hold, cells.length * HALF, Component.text("Cargo"));
        for (int i = 0; i < cells.length; i++) {
            ItemStack[] items = craft.blocks.cargo.get(cells[i]);
            if (items == null) {
                items = ((Container) craft.blocks.tiles.get(cells[i])).getSnapshotInventory().getContents();
            }
            for (int slot = 0; slot < HALF; slot++) {
                hold.inventory.setItem(i * HALF + slot, items[slot]);
            }
            holds.put(cells[i], hold);
        }
        return hold;
    }

    /** Locked, or a treasure chest whose contents are not decided until it is opened in the world. */
    private boolean sealed(int cell) {
        BlockState state = craft.blocks.tiles.get(cell);
        return state instanceof Container container && container.isLocked()
            || state instanceof Lootable lootable && lootable.hasLootTable();
    }

    private int partner(int cell) {
        BlockData data = craft.blocks.data[cell];
        if (!(data instanceof Chest chest) || chest.getType() == Chest.Type.SINGLE) {
            return -1;
        }
        BlockFace facing = chest.getFacing();
        // The left half's partner is clockwise of the way the chest faces.
        int sign = chest.getType() == Chest.Type.LEFT ? 1 : -1;
        long at = craft.blocks.cells[cell];
        int other = craft.hull.indexOf(
            Cells.x(at) - facing.getModZ() * sign, Cells.y(at), Cells.z(at) + facing.getModX() * sign);
        return other >= 0 && craft.blocks.data[other] instanceof Chest match
            && match.getMaterial() == chest.getMaterial() && match.getFacing() == facing
            && match.getType() != chest.getType() && match.getType() != Chest.Type.SINGLE ? other : -1;
    }

    /** Copies everything open or opened back to the craft's blocks. */
    void store() {
        for (Hold hold : holds.values()) {
            for (int i = 0; i < hold.cells.length; i++) {
                craft.blocks.cargo.put(hold.cells[i],
                    Arrays.copyOfRange(hold.inventory.getContents(), i * HALF, (i + 1) * HALF));
            }
        }
    }

    void closeAll() {
        for (Hold hold : holds.values()) {
            for (HumanEntity viewer : List.copyOf(hold.inventory.getViewers())) {
                viewer.closeInventory();
            }
        }
        store();
    }

    /** Burns one item of fuel from the holds. Returns the seconds it lasts, or 0 when there is none. */
    double burn(Set<Material> fuels) {
        for (int cell : new ArrayList<>(craft.blocks.tiles.keySet())) {
            Hold hold = isHold(cell) ? hold(cell) : null;
            if (hold == null) {
                continue;
            }
            for (ItemStack item : hold.inventory.getContents()) {
                double seconds = item == null || !fuels.contains(item.getType()) ? 0 : seconds(item.getType());
                if (seconds > 0) {
                    hold.inventory.removeItem(item.asOne());
                    return seconds;
                }
            }
        }
        return 0;
    }

    static double seconds(Material material) {
        ItemType type = material.asItemType();
        return type != null && type.isFuel() ? type.getBurnDuration() / 20.0 : 0;
    }
}
