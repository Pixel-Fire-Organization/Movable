package dev.pixelfire.movable.craft;

import dev.pixelfire.movable.core.geom.Cells;
import dev.pixelfire.movable.core.store.CraftRecord;
import dev.pixelfire.movable.core.store.CraftRecord.Site;
import dev.pixelfire.movable.core.store.CraftRecord.State;
import java.io.IOException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.function.Consumer;
import java.util.logging.Level;
import java.util.logging.Logger;
import org.bukkit.Bukkit;
import org.bukkit.Chunk;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.entity.Player;

/**
 * Puts crafts right after a crash, and brings back stowed ones.
 *
 * <p>A craft whose block data is on disk may also be in the world, at the place it left or the place it
 * docked, depending on which chunks were saved. If it is found at any recent site, that copy is kept and
 * the block data dropped. Only a craft found nowhere is rebuilt.
 */
public final class Recovery {
    private static final double MATCH = 0.9;

    private final CraftManager manager;
    private final Logger log;

    public Recovery(CraftManager manager, Logger log) {
        this.manager = manager;
        this.log = log;
    }

    public void afterStart() {
        for (CraftRecord record : List.copyOf(manager.store().all())) {
            if (record.state == State.ACTIVE || record.state == State.DOCKED && record.payload != null) {
                withChunks(record, record.sites, () -> settle(record));
            }
        }
    }

    private void settle(CraftRecord record) {
        Blocks blocks;
        try {
            blocks = Blocks.from(record);
        } catch (IOException e) {
            log.log(Level.SEVERE, "Craft " + record.name + " (" + record.id + ") cannot be read back", e);
            return;
        }
        for (Site site : record.sites) {
            if (share(blocks, site) >= MATCH) {
                int missing = fillGaps(blocks, site);
                log.info("Craft " + record.name + " is in the world at " + describe(site)
                    + (missing == 0 ? "" : ", " + missing + " missing blocks were put back"));
                record.sites.clear();
                record.sites.add(site);
                record.state = State.DOCKED;
                record.payload = null;
                manager.store().save(record);
                return;
            }
        }
        if (record.payload == null) {
            log.severe("Craft " + record.name + " (" + record.id + ") is missing and has no block data");
            return;
        }
        if (fits(blocks, record.site())) {
            place(record, blocks, record.site());
            log.info("Craft " + record.name + " was rebuilt at " + describe(record.site()));
        } else {
            record.state = State.STOWED;
            manager.store().save(record);
            log.info("Craft " + record.name + " was stowed: there is no room at " + describe(record.site()));
        }
    }

    /** Rebuilds a stowed craft at or near its last site. The outcome is null, or why not. */
    public void recall(CraftRecord record, Player player, Consumer<Refusal> done) {
        List<Site> spots = Dock.around(record.site(), manager.settings().searchRadius());
        withChunks(record, List.of(record.site()), () -> {
            if (record.state != State.STOWED) {
                done.accept(new Refusal("busy"));
                return;
            }
            Blocks blocks;
            try {
                blocks = Blocks.from(record);
            } catch (IOException e) {
                log.log(Level.SEVERE, "Craft " + record.name + " cannot be read back", e);
                done.accept(new Refusal("changed"));
                return;
            }
            for (Site site : spots) {
                if (fits(blocks, site)) {
                    if (player != null && manager.settings().probe()
                        && new Protection(Bukkit.getWorld(site.world()), site, blocks.cells, player)
                            .run(System.nanoTime() + Long.MAX_VALUE / 2) != Protection.Answer.ALLOWED) {
                        done.accept(new Refusal("protected"));
                        return;
                    }
                    record.sites.clear();
                    record.sites.add(new Site(
                        site.world(), site.x(), site.y(), site.z(), site.quarters(), System.currentTimeMillis()));
                    place(record, blocks, record.site());
                    done.accept(null);
                    return;
                }
            }
            done.accept(new Refusal("recall-blocked", "name", record.name, "where", describe(record.site())));
        });
    }

    static String describe(Site site) {
        World world = Bukkit.getWorld(site.world());
        return site.x() + ", " + site.y() + ", " + site.z() + (world == null ? "" : " in " + world.getName());
    }

    public static String where(CraftRecord record) {
        return describe(record.site());
    }

    private void place(CraftRecord record, Blocks blocks, Site site) {
        World world = Bukkit.getWorld(site.world());
        for (int pass = 0; pass < 2; pass++) {
            for (int i = 0; i < blocks.cells.length; i++) {
                if (blocks.tiles.containsKey(i) == (pass == 1)) {
                    blocks.place(i, world, site);
                }
            }
        }
        // The block data stays until the world has had time to be saved.
        record.state = State.DOCKED;
        manager.store().save(record);
    }

    /**
     * Puts back what is missing from a craft that is mostly there. The world was saved while it was being
     * lifted or placed; had a player taken those blocks, there would be no block data to put back.
     */
    private static int fillGaps(Blocks blocks, Site site) {
        World world = Bukkit.getWorld(site.world());
        int filled = 0;
        for (int i = 0; i < blocks.cells.length; i++) {
            Block block = Blocks.at(world, site, blocks.cells[i]);
            if (block.getType() != blocks.data[i].getMaterial() && Blocks.replaceable(block)) {
                blocks.place(i, world, site);
                filled++;
            }
        }
        return filled;
    }

    private static double share(Blocks blocks, Site site) {
        World world = Bukkit.getWorld(site.world());
        int same = 0;
        int solid = 0;
        for (int i = 0; i < blocks.cells.length; i++) {
            Material material = blocks.data[i].getMaterial();
            if (material.isAir()) {
                continue;
            }
            solid++;
            if (Blocks.at(world, site, blocks.cells[i]).getType() == material) {
                same++;
            }
        }
        return solid == 0 ? 1 : (double) same / solid;
    }

    /** Whether every block could be put here, counting blocks that are already the right one. */
    private boolean fits(Blocks blocks, Site site) {
        World world = Bukkit.getWorld(site.world());
        for (int i = 0; i < blocks.cells.length; i++) {
            long turned = Cells.turn(blocks.cells[i], site.quarters());
            int y = site.y() + Cells.y(turned);
            if (y < world.getMinHeight() || y >= world.getMaxHeight()) {
                return false;
            }
            Block block = Blocks.at(world, site, blocks.cells[i]);
            if (block.getType() != blocks.data[i].getMaterial() && !Blocks.replaceable(block)
                || manager.isLocked(block)) {
                return false;
            }
        }
        return true;
    }

    private void withChunks(CraftRecord record, List<Site> sites, Runnable then) {
        List<CompletableFuture<Chunk>> loading = new ArrayList<>();
        for (Site site : sites) {
            World world = Bukkit.getWorld(site.world());
            if (world == null) {
                log.warning("Craft " + record.name + " is in a world that is not loaded and was left alone");
                return;
            }
            Set<Long> chunks = new HashSet<>();
            int margin = manager.settings().searchRadius();
            for (long cell : record.cells) {
                long turned = Cells.turn(cell, site.quarters());
                for (int side = -margin; side <= margin; side += Math.max(1, margin)) {
                    chunks.add(Cells.pack(site.x() + Cells.x(turned) + side >> 4, 0, site.z() + Cells.z(turned) + side >> 4));
                    chunks.add(Cells.pack(site.x() + Cells.x(turned) + side >> 4, 0, site.z() + Cells.z(turned) - side >> 4));
                }
            }
            for (long chunk : chunks) {
                loading.add(world.getChunkAtAsync(Cells.x(chunk), Cells.z(chunk)));
            }
        }
        CompletableFuture.allOf(loading.toArray(CompletableFuture[]::new)).whenComplete((nothing, error) -> {
            if (error != null) {
                log.log(Level.SEVERE, "Chunks for craft " + record.name + " could not be loaded", error);
            } else {
                // Chunk futures complete on the main thread.
                then.run();
            }
        });
    }
}
