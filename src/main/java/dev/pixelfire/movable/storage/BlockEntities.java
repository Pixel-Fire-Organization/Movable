package dev.pixelfire.movable.storage;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.ArrayList;
import java.util.List;
import org.bukkit.Bukkit;
import org.bukkit.block.Block;
import org.bukkit.block.BlockState;
import org.bukkit.block.Campfire;
import org.bukkit.entity.HumanEntity;
import org.bukkit.inventory.BlockInventoryHolder;
import org.bukkit.structure.Structure;
import org.bukkit.util.BlockVector;

/** Moves chests, signs and other blocks with data out of the world and to and from bytes. */
public final class BlockEntities {
    private BlockEntities() {
    }

    /** Loads the server's structure code ahead of its first use. */
    public static void warmUp() {
        try {
            Bukkit.getStructureManager().saveStructure(
                new ByteArrayOutputStream(), Bukkit.getStructureManager().createStructure());
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /** One block with all its data, in the server's own structure format, which it upgrades between versions. */
    public static byte[] save(Block block) {
        Structure structure = Bukkit.getStructureManager().createStructure();
        structure.fill(block.getLocation(), new BlockVector(1, 1, 1), false);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try {
            Bukkit.getStructureManager().saveStructure(out, structure);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        return out.toByteArray();
    }

    public static BlockState load(byte[] bytes) throws IOException {
        Structure structure = Bukkit.getStructureManager().loadStructure(new ByteArrayInputStream(bytes));
        List<BlockState> blocks = structure.getPalettes().isEmpty()
            ? List.of() : structure.getPalettes().getFirst().getBlocks();
        if (blocks.size() != 1) {
            throw new IOException("expected one block, found " + blocks.size());
        }
        return blocks.getFirst();
    }

    /**
     * Empties a block that has already been captured, so that removing it does not scatter its contents,
     * and closes it for anyone looking inside.
     */
    public static void empty(Block block) {
        BlockState state = block.getState(false);
        if (state instanceof BlockInventoryHolder holder) {
            for (HumanEntity viewer : new ArrayList<>(holder.getInventory().getViewers())) {
                viewer.closeInventory();
            }
            holder.getInventory().clear();
        } else if (state instanceof Campfire campfire) {
            for (int i = 0; i < campfire.getSize(); i++) {
                campfire.setItem(i, null);
            }
        }
    }
}
