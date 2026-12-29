package dev.pixelfire.movable.interact;

import dev.pixelfire.movable.core.store.CraftRecord;
import dev.pixelfire.movable.core.store.CraftRecord.Site;
import dev.pixelfire.movable.craft.CraftManager;
import dev.pixelfire.movable.storage.CraftStore;
import java.util.List;
import org.bukkit.block.Block;
import org.bukkit.entity.Player;
import org.bukkit.event.Cancellable;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockBurnEvent;
import org.bukkit.event.block.BlockExplodeEvent;
import org.bukkit.event.block.BlockFromToEvent;
import org.bukkit.event.block.BlockPistonExtendEvent;
import org.bukkit.event.block.BlockPistonRetractEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.entity.EntityChangeBlockEvent;
import org.bukkit.event.entity.EntityExplodeEvent;

/**
 * Watches changes to blocks of crafts. Blocks being lifted or placed cannot be changed. Changing a craft
 * that docked recently drops its second copy on disk, which would otherwise bring the old blocks back
 * after a crash.
 */
public final class DockedBlocksListener implements Listener {
    private final CraftManager manager;
    private final CraftStore store;

    public DockedBlocksListener(CraftManager manager, CraftStore store) {
        this.manager = manager;
        this.store = store;
    }

    private void guard(Cancellable event, List<Block> blocks) {
        for (Block block : blocks) {
            if (manager.isLocked(block)) {
                event.setCancelled(true);
                return;
            }
        }
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void guardBreak(BlockBreakEvent event) {
        guard(event, List.of(event.getBlock()));
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void guardPlace(BlockPlaceEvent event) {
        guard(event, List.of(event.getBlock()));
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void guardFlow(BlockFromToEvent event) {
        guard(event, List.of(event.getBlock(), event.getToBlock()));
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void guardEntity(EntityChangeBlockEvent event) {
        guard(event, List.of(event.getBlock()));
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void guardPush(BlockPistonExtendEvent event) {
        guard(event, event.getBlocks());
        guard(event, List.of(event.getBlock().getRelative(event.getDirection(), event.getBlocks().size() + 1)));
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void guardPull(BlockPistonRetractEvent event) {
        guard(event, event.getBlocks());
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void guardExplosion(EntityExplodeEvent event) {
        event.blockList().removeIf(manager::isLocked);
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void guardExplosion(BlockExplodeEvent event) {
        event.blockList().removeIf(manager::isLocked);
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onBreak(BlockBreakEvent event) {
        if (event.getClass() == BlockBreakEvent.class) {
            changed(event.getBlock(), event.getPlayer());
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onBurn(BlockBurnEvent event) {
        changed(event.getBlock(), null);
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onExplosion(EntityExplodeEvent event) {
        event.blockList().forEach(block -> changed(block, null));
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onExplosion(BlockExplodeEvent event) {
        event.blockList().forEach(block -> changed(block, null));
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onPush(BlockPistonExtendEvent event) {
        event.getBlocks().forEach(block -> changed(block, null));
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onPull(BlockPistonRetractEvent event) {
        event.getBlocks().forEach(block -> changed(block, null));
    }

    private void changed(Block block, Player by) {
        CraftRecord record = store.covering(block.getWorld().getUID(), block.getX(), block.getY(), block.getZ());
        if (record == null) {
            return;
        }
        Site site = record.site();
        if (site.x() == block.getX() && site.y() == block.getY() && site.z() == block.getZ()) {
            store.delete(record);
            if (by != null) {
                manager.messages().send(by, "removed", "name", record.name);
            }
        } else if (record.payload != null) {
            record.payload = null;
            store.save(record);
        }
    }
}
