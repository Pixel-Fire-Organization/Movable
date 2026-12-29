package dev.pixelfire.movable.interact;

import dev.pixelfire.movable.craft.Craft;
import dev.pixelfire.movable.craft.CraftClicks;
import dev.pixelfire.movable.craft.CraftManager;
import net.kyori.adventure.text.Component;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDismountEvent;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.inventory.InventoryCloseEvent;
import org.bukkit.event.player.PlayerInteractEntityEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.world.WorldUnloadEvent;
import org.bukkit.inventory.EquipmentSlot;

/** Active crafts: clicking their blocks and getting off. */
public final class AboardListener implements Listener {
    private final CraftManager manager;
    private final CraftClicks clicks;

    public AboardListener(CraftManager manager) {
        this.manager = manager;
        this.clicks = new CraftClicks(manager);
    }

    @EventHandler(ignoreCancelled = true)
    public void onClick(PlayerInteractEntityEvent event) {
        Craft craft = manager.byClickBox(event.getRightClicked());
        if (craft == null || event.getHand() != EquipmentSlot.HAND) {
            return;
        }
        event.setCancelled(true);
        clicks.click(craft, event.getPlayer());
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onDismount(EntityDismountEvent event) {
        if (!manager.dismounting(event.getDismounted(), event.getEntity(), event.isCancellable())) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.LOW)
    public void onDeath(PlayerDeathEvent event) {
        Component message = manager.deathMessage(event.getEntity());
        if (message != null && event.deathMessage() != null) {
            event.deathMessage(message);
        }
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onQuit(PlayerQuitEvent event) {
        manager.quit(event.getPlayer());
    }

    @EventHandler
    public void onClose(InventoryCloseEvent event) {
        clicks.closed(event.getInventory());
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onUnload(WorldUnloadEvent event) {
        manager.dockAll(event.getWorld());
    }
}
